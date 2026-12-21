package com.roxymayford.roxterm.ui.settings.hub

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.roxymayford.roxterm.domain.model.ServerHistoryPoint
import com.roxymayford.roxterm.domain.model.ServerMetricFormatter
import com.roxymayford.roxterm.domain.model.ServerMonitorSnapshot
import com.roxymayford.roxterm.domain.model.ServerRamProcessEntry
import com.roxymayford.roxterm.domain.model.ServerResourceMetrics
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

private val ChartCardBg = Color(0xFF14121B)
private val ChartCardBorder = Color(0xFF2A2638)
private val ChartGridLine = Color(0xFF262234)
private val ChartViolet = Color(0xFF9C6BFF)
private val ChartVioletAreaTop = Color(0x449C6BFF)
private val ChartCyan = Color(0xFF22B8FF)
private val ChartPeakGrey = Color(0xFF9CA3AF)
private val ChartTextPrimary = Color(0xFFF3F4F6)
private val ChartTextMuted = Color(0xFF9CA3AF)
private val ChartTooltipBg = Color(0xF21D192B)
private val ChartTooltipBorder = Color(0xFF4B4268)
private val ChartHairline = Color(0xB3E2E8F0)

private val AgentEmeraldText = Color(0xFF34D399)
private val AgentEmeraldBg = Color(0xFF0A2A20)
private val AgentEmeraldBorder = Color(0xFF10B981)
private val AgentAmberText = Color(0xFFFBBF24)
private val AgentAmberBg = Color(0xFF2C1F08)
private val AgentAmberBorder = Color(0xFFF59E0B)
private val AgentRedText = Color(0xFFF87171)
private val AgentRedBg = Color(0xFF2D1215)
private val AgentRedBorder = Color(0xFFEF4444)

private val RamAvailableSlate = Color(0xFF475569)
private val RamTrackBg = Color(0xFF1E1B29)
private val ProcessBarBrush = Brush.horizontalGradient(colors = listOf(ChartViolet, ChartCyan))

private const val GRID_LINE_COUNT = 5
private const val AGENT_RAM_SOFT_LIMIT_MB = 20f
private const val AGENT_RAM_HARD_LIMIT_MB = 28f

/**
 * Kumpulan 5 kartu grafik pemantauan server bergaya gelap-ungu SemutSSH (`Pemakaian CPU`,
 * `Pemakaian memori`, `Load rata-rata (1 menit)`, `Pemakaian disk`, dan `Jaringan`) lengkap
 * dengan interaksi ketuk/seret untuk garis vertikal dan tooltip titik waktu.
 */
@Composable
internal fun ServerMonitorChartsSection(
    snapshot: ServerMonitorSnapshot?,
    modifier: Modifier = Modifier
) {
    if (snapshot == null) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(ChartCardBg)
                .border(1.dp, ChartCardBorder, RoundedCornerShape(8.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "GRAFIK METRIK SERVER",
                color = ChartTextPrimary,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )
            Text(
                text = "Menunggu sampel pertama dari agen monitor server...",
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        }
        return
    }

    val res = snapshot.resources
    val history = snapshot.history
    val latestPoint = history.lastOrNull()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ServerQuickStatusBar(resources = res)

        // 1. Pemakaian CPU
        val cpuAvg = latestPoint?.cpuAvg ?: res.cpuPercent
        val cpuPeak = latestPoint?.cpuPeak ?: res.cpuPercent
        SemutMetricChartCard(
            title = "Pemakaian CPU",
            subtitle = "${res.cpuCores} core · Load ${formatDecimals(res.load1, 2)}",
            legendItems = listOf(
                ChartLegendItem(
                    label = "Rata-rata ${formatDecimals(cpuAvg, 1)}%",
                    color = ChartViolet,
                    isDashed = false
                ),
                ChartLegendItem(
                    label = "Puncak ${formatDecimals(cpuPeak, 1)}%",
                    color = ChartPeakGrey,
                    isDashed = true
                )
            ),
            points = history,
            yMax = 100f,
            yTickFormatter = { tick -> "${tick.roundToInt()}%" },
            primaryValueOf = { it.cpuAvg },
            secondaryValueOf = { it.cpuPeak },
            secondaryColor = ChartPeakGrey,
            secondaryDashed = true,
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine("Rata-rata: ${formatDecimals(pt.cpuAvg, 1)}%", ChartViolet),
                    ChartTooltipLine("Puncak: ${formatDecimals(pt.cpuPeak, 1)}%", ChartPeakGrey)
                )
            }
        )

        // 2. Pemakaian memori
        val fallbackMemPct = if (res.memTotalMb > 0L) {
            (res.memUsedMb.toFloat() * 100f / res.memTotalMb.toFloat()).coerceIn(0f, 100f)
        } else {
            0f
        }
        val memPct = latestPoint?.memPct ?: fallbackMemPct
        SemutMetricChartCard(
            title = "Pemakaian memori",
            subtitle = "${res.memUsedMb} / ${res.memTotalMb} MB terpakai",
            legendItems = listOf(
                ChartLegendItem(
                    label = "Memori ${formatDecimals(memPct, 1)}%",
                    color = ChartViolet,
                    isDashed = false
                )
            ),
            points = history,
            yMax = 100f,
            yTickFormatter = { tick -> "${tick.roundToInt()}%" },
            primaryValueOf = { it.memPct },
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine("Memori: ${formatDecimals(pt.memPct, 1)}%", ChartViolet)
                )
            }
        )

        // 3. Load rata-rata (1 menit)
        val currentLoad1 = latestPoint?.load1 ?: res.load1
        val maxLoadInHistory = history.maxOfOrNull { it.load1 } ?: 0f
        val loadYMax = computeNiceLoadCeiling(maxOf(maxLoadInHistory, res.load1))
        SemutMetricChartCard(
            title = "Load rata-rata (1 menit)",
            subtitle = "5m: ${formatDecimals(res.load5, 2)} · 15m: ${formatDecimals(res.load15, 2)}",
            legendItems = listOf(
                ChartLegendItem(
                    label = "Load ${formatDecimals(currentLoad1, 2)}",
                    color = ChartViolet,
                    isDashed = false
                )
            ),
            points = history,
            yMax = loadYMax,
            yTickFormatter = { tick ->
                if (loadYMax <= 2.5f) formatDecimals(tick, 2) else formatDecimals(tick, 1)
            },
            primaryValueOf = { it.load1 },
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine("Load 1m: ${formatDecimals(pt.load1, 2)}", ChartViolet)
                )
            }
        )

        // 4. Pemakaian disk
        val fallbackDiskPct = if (res.diskTotalGb > 0f) {
            (res.diskUsedGb * 100f / res.diskTotalGb).coerceIn(0f, 100f)
        } else {
            0f
        }
        val diskPct = latestPoint?.diskPct ?: fallbackDiskPct
        SemutMetricChartCard(
            title = "Pemakaian disk",
            subtitle = "/ · ${formatDecimals(res.diskUsedGb, 1)} / ${formatDecimals(res.diskTotalGb, 1)} GB",
            legendItems = listOf(
                ChartLegendItem(
                    label = "Disk ${formatDecimals(diskPct, 1)}%",
                    color = ChartViolet,
                    isDashed = false
                )
            ),
            points = history,
            yMax = 100f,
            yTickFormatter = { tick -> "${tick.roundToInt()}%" },
            primaryValueOf = { it.diskPct },
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine("Disk /: ${formatDecimals(pt.diskPct, 1)}%", ChartViolet)
                )
            }
        )

        // 5. Jaringan
        val rxBps = latestPoint?.netRxBps ?: res.netRxBps
        val txBps = latestPoint?.netTxBps ?: res.netTxBps
        val maxNetHistory = history.maxOfOrNull { maxOf(it.netRxBps, it.netTxBps) } ?: 0f
        val netYMax = computeNiceBytesCeiling(maxOf(maxNetHistory, rxBps, txBps))
        SemutMetricChartCard(
            title = "Jaringan",
            subtitle = "Non-loopback delta/dtk",
            legendItems = listOf(
                ChartLegendItem(
                    label = "Masuk ${ServerMetricFormatter.formatRateBps(rxBps)}",
                    color = ChartViolet,
                    isDashed = false
                ),
                ChartLegendItem(
                    label = "Keluar ${ServerMetricFormatter.formatRateBps(txBps)}",
                    color = ChartCyan,
                    isDashed = false
                )
            ),
            points = history,
            yMax = netYMax,
            yTickFormatter = { tick -> ServerMetricFormatter.formatAxisBytes(tick) },
            primaryValueOf = { it.netRxBps },
            secondaryValueOf = { it.netTxBps },
            secondaryColor = ChartCyan,
            secondaryDashed = false,
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine(
                        "Masuk: ${ServerMetricFormatter.formatRateBps(pt.netRxBps)}",
                        ChartViolet
                    ),
                    ChartTooltipLine(
                        "Keluar: ${ServerMetricFormatter.formatRateBps(pt.netTxBps)}",
                        ChartCyan
                    )
                )
            }
        )
    }
}

/**
 * Kartu Task Manager RAM Server: lencana pemakaian RAM agen (`< 28 MB`), bar segmen tumpuk
 * (Aplikasi, Cache+Buf, Tersedia), info Swap, serta tabel 10 proses teratas berdasarkan RSS.
 */
@Composable
internal fun ServerRamTaskManagerCard(
    snapshot: ServerMonitorSnapshot?,
    modifier: Modifier = Modifier
) {
    if (snapshot == null) return

    val res = snapshot.resources
    val processes = snapshot.topRamProcesses
    val totalMb = res.memTotalMb.coerceAtLeast(1L)
    val usedMb = res.memUsedMb.coerceIn(0L, totalMb)
    val cacheBufRawMb = (res.memCachedMb + res.memBuffersMb).coerceAtLeast(0L)
    val availableMb = res.memAvailableMb.coerceIn(0L, totalMb)

    val usedWeight = usedMb.toFloat() / totalMb.toFloat()
    val remainingAfterUsed = (totalMb - usedMb).coerceAtLeast(0L)
    val cacheBarMb = cacheBufRawMb.coerceAtMost(remainingAfterUsed)
    val cacheWeight = cacheBarMb.toFloat() / totalMb.toFloat()
    val freeWeight = (1f - usedWeight - cacheWeight).coerceIn(0f, 1f)

    val maxProcRssMb = processes.maxOfOrNull { it.rssMb }?.coerceAtLeast(1f) ?: 1f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TASK MANAGER · PEMAKAIAN RAM",
                color = ChartTextPrimary,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            AgentRamCapBadge(
                agentPeakRamMb = res.agentPeakRamMb,
                showCapText = true
            )
        }

        // Stacked segmented RAM bar
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(RamTrackBg)
                    .border(1.dp, ChartCardBorder, RoundedCornerShape(4.dp))
            ) {
                if (usedWeight > 0.002f) {
                    Box(
                        modifier = Modifier
                            .weight(usedWeight)
                            .fillMaxHeight()
                            .background(ChartViolet)
                    )
                }
                if (cacheWeight > 0.002f) {
                    Box(
                        modifier = Modifier
                            .weight(cacheWeight)
                            .fillMaxHeight()
                            .background(ChartCyan)
                    )
                }
                if (freeWeight > 0.002f) {
                    Box(
                        modifier = Modifier
                            .weight(freeWeight)
                            .fillMaxHeight()
                            .background(RamAvailableSlate)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RamSegmentLegend(
                    dotColor = ChartViolet,
                    label = "Aplikasi ${usedMb}M",
                    modifier = Modifier.weight(1f)
                )
                RamSegmentLegend(
                    dotColor = ChartCyan,
                    label = "Cache+Buf ${cacheBufRawMb}M",
                    modifier = Modifier.weight(1f)
                )
                RamSegmentLegend(
                    dotColor = RamAvailableSlate,
                    label = "Tersedia ${availableMb}M",
                    modifier = Modifier.weight(1f)
                )
            }

            val swapText = if (res.swapTotalMb > 0L) {
                val swapPct = ((res.swapUsedMb.toFloat() / res.swapTotalMb.toFloat()) * 100f)
                    .coerceIn(0f, 100f)
                "Swap: ${res.swapUsedMb} / ${res.swapTotalMb} MB (${formatDecimals(swapPct, 0)}%) · " +
                    "Total RAM: ${res.memTotalMb} MB"
            } else {
                "Swap: Tidak aktif (0 MB) · Total RAM: ${res.memTotalMb} MB"
            }
            Text(
                text = swapText,
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(ChartGridLine)
        )

        if (processes.isEmpty()) {
            Text(
                text = "Daftar proses teratas tidak tersedia pada snapshot ini.",
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "PID / PROSES",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    )
                    Text(
                        text = "RSS · % RAM",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 10.sp
                    )
                }

                val topTen = processes.take(10)
                for (index in topTen.indices) {
                    RamProcessBreakdownRow(
                        entry = topTen[index],
                        maxProcessRssMb = maxProcRssMb
                    )
                }
            }
        }
    }
}

/**
 * Lencana status pemakaian RAM puncak agen monitor terhadap batas cgroup `28 MB`.
 */
@Composable
internal fun AgentRamCapBadge(
    agentPeakRamMb: Float,
    showCapText: Boolean = false,
    modifier: Modifier = Modifier
) {
    val safeRam = agentPeakRamMb.coerceAtLeast(0f)
    val (bgColor, borderColor, textColor) = when {
        safeRam > AGENT_RAM_HARD_LIMIT_MB -> Triple(AgentRedBg, AgentRedBorder, AgentRedText)
        safeRam >= AGENT_RAM_SOFT_LIMIT_MB -> Triple(AgentAmberBg, AgentAmberBorder, AgentAmberText)
        else -> Triple(AgentEmeraldBg, AgentEmeraldBorder, AgentEmeraldText)
    }
    val label = if (showCapText) {
        "Agen: ${formatDecimals(safeRam, 1)} MB / batas 28 MB"
    } else {
        "RAM Agen: ${formatDecimals(safeRam, 1)} MB (< 28 MB)"
    }

    Text(
        text = label,
        color = textColor,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

@Composable
private fun ServerQuickStatusBar(resources: ServerResourceMetrics) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        QuickStatTile(
            label = "Uptime",
            value = formatCompactUptime(resources.uptimeSec),
            modifier = Modifier.weight(1f)
        )
        QuickStatTile(
            label = "tmux",
            value = "${resources.tmuxSessionCount} sesi",
            modifier = Modifier.weight(1f)
        )
        QuickStatTile(
            label = "SSH",
            value = "${resources.sshClientCount} klien",
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun QuickStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(RamTrackBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = label,
            color = ChartTextMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            maxLines = 1
        )
        Text(
            text = value,
            color = ChartTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private data class ChartLegendItem(
    val label: String,
    val color: Color,
    val isDashed: Boolean
)

private data class ChartTooltipLine(
    val text: String,
    val color: Color
)

@Composable
private fun SemutMetricChartCard(
    title: String,
    subtitle: String,
    legendItems: List<ChartLegendItem>,
    points: List<ServerHistoryPoint>,
    yMax: Float,
    yTickFormatter: (Float) -> String,
    primaryValueOf: (ServerHistoryPoint) -> Float,
    secondaryValueOf: ((ServerHistoryPoint) -> Float)? = null,
    secondaryColor: Color = ChartCyan,
    secondaryDashed: Boolean = false,
    tooltipLinesOf: (ServerHistoryPoint) -> List<ChartTooltipLine>
) {
    var selectedIndex by remember { mutableStateOf<Int?>(null) }
    val activeIndex = selectedIndex?.takeIf { points.isNotEmpty() }?.coerceIn(0, points.lastIndex)
    val latestPoints by rememberUpdatedState(points)
    val latestActiveIndex by rememberUpdatedState(activeIndex)

    val primaryLinePath = remember { Path() }
    val primaryFillPath = remember { Path() }
    val secondaryLinePath = remember { Path() }
    val gridDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }
    val peakDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) }

    val safeYMax = yMax.coerceAtLeast(0.001f)
    val yTickLabels = remember(safeYMax, yTickFormatter) {
        List(GRID_LINE_COUNT) { idx ->
            val ratio = (GRID_LINE_COUNT - 1 - idx).toFloat() / (GRID_LINE_COUNT - 1).toFloat()
            yTickFormatter(safeYMax * ratio)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header + Legend
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    color = ChartTextPrimary,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
                Text(
                    text = subtitle,
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                for (i in legendItems.indices) {
                    val item = legendItems[i]
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (item.isDashed) {
                            Text(
                                text = "--",
                                color = item.color,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(item.color)
                            )
                        }
                        Text(
                            text = item.label,
                            color = ChartTextPrimary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Y-axis + Plot Canvas + Interactive Tooltip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .width(38.dp)
                    .fillMaxHeight()
                    .padding(vertical = 2.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                for (i in yTickLabels.indices) {
                    Text(
                        text = yTickLabels[i],
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1,
                        textAlign = TextAlign.End
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val pts = latestPoints
                            if (pts.isEmpty() || size.width <= 0) return@detectTapGestures
                            val idx = mapXToPointIndex(offset.x, size.width.toFloat(), pts.size)
                            selectedIndex = if (latestActiveIndex == idx) null else idx
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val pts = latestPoints
                                if (pts.isEmpty() || size.width <= 0) return@detectHorizontalDragGestures
                                selectedIndex = mapXToPointIndex(
                                    offset.x,
                                    size.width.toFloat(),
                                    pts.size
                                )
                            },
                            onHorizontalDrag = { change, _ ->
                                val pts = latestPoints
                                if (pts.isEmpty() || size.width <= 0) return@detectHorizontalDragGestures
                                change.consume()
                                selectedIndex = mapXToPointIndex(
                                    change.position.x,
                                    size.width.toFloat(),
                                    pts.size
                                )
                            }
                        )
                    }
                    .drawWithCache {
                        val verticalPad = 4.dp.toPx()
                        val usableHeight = (size.height - verticalPad * 2f).coerceAtLeast(1f)
                        val plotBottom = verticalPad + usableHeight
                        val primaryStrokePx = 2.dp.toPx()
                        val secondaryStrokePx = 1.6.dp.toPx()
                        val gridStrokePx = 1.dp.toPx()
                        val hairlineStrokePx = 1.dp.toPx()
                        val dotRadiusPx = 3.8.dp.toPx()
                        val dotInnerPx = 2.dp.toPx()
                        val primaryStroke = Stroke(
                            width = primaryStrokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val secondaryStroke = Stroke(
                            width = secondaryStrokePx,
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = if (secondaryDashed) peakDashEffect else null
                        )
                        val fillBrush = Brush.verticalGradient(
                            colors = listOf(ChartVioletAreaTop, Color.Transparent),
                            startY = verticalPad,
                            endY = plotBottom
                        )

                        onDrawBehind {
                            // 5 horizontal dashed grid lines
                            for (g in 0 until GRID_LINE_COUNT) {
                                val gy = verticalPad +
                                    (g.toFloat() / (GRID_LINE_COUNT - 1).toFloat()) * usableHeight
                                drawLine(
                                    color = ChartGridLine,
                                    start = Offset(0f, gy),
                                    end = Offset(size.width, gy),
                                    strokeWidth = gridStrokePx,
                                    pathEffect = gridDashEffect
                                )
                            }

                            if (points.isEmpty()) return@onDrawBehind

                            val count = points.size
                            primaryLinePath.rewind()
                            primaryFillPath.rewind()
                            secondaryLinePath.rewind()

                            if (count == 1) {
                                val pt = points[0]
                                val py = valueToY(primaryValueOf(pt), safeYMax, verticalPad, usableHeight)
                                val cx = size.width * 0.5f

                                primaryFillPath.moveTo(0f, plotBottom)
                                primaryFillPath.lineTo(0f, py)
                                primaryFillPath.lineTo(size.width, py)
                                primaryFillPath.lineTo(size.width, plotBottom)
                                primaryFillPath.close()
                                drawPath(path = primaryFillPath, brush = fillBrush)

                                if (secondaryValueOf != null) {
                                    val sy = valueToY(
                                        secondaryValueOf(pt),
                                        safeYMax,
                                        verticalPad,
                                        usableHeight
                                    )
                                    drawLine(
                                        color = secondaryColor,
                                        start = Offset(0f, sy),
                                        end = Offset(size.width, sy),
                                        strokeWidth = secondaryStrokePx,
                                        pathEffect = if (secondaryDashed) peakDashEffect else null
                                    )
                                }

                                drawLine(
                                    color = ChartViolet,
                                    start = Offset(0f, py),
                                    end = Offset(size.width, py),
                                    strokeWidth = primaryStrokePx
                                )
                                drawCircle(color = ChartViolet, radius = dotRadiusPx, center = Offset(cx, py))
                            } else {
                                val denom = (count - 1).toFloat()
                                var prevX = 0f
                                var prevPy = valueToY(
                                    primaryValueOf(points[0]),
                                    safeYMax,
                                    verticalPad,
                                    usableHeight
                                )
                                var prevSy = if (secondaryValueOf != null) {
                                    valueToY(
                                        secondaryValueOf(points[0]),
                                        safeYMax,
                                        verticalPad,
                                        usableHeight
                                    )
                                } else {
                                    0f
                                }

                                primaryLinePath.moveTo(0f, prevPy)
                                primaryFillPath.moveTo(0f, plotBottom)
                                primaryFillPath.lineTo(0f, prevPy)
                                if (secondaryValueOf != null) {
                                    secondaryLinePath.moveTo(0f, prevSy)
                                }

                                for (i in 1 until count) {
                                    val pt = points[i]
                                    val x = (i.toFloat() / denom) * size.width
                                    val py = valueToY(
                                        primaryValueOf(pt),
                                        safeYMax,
                                        verticalPad,
                                        usableHeight
                                    )
                                    val midX = (prevX + x) * 0.5f

                                    primaryLinePath.cubicTo(midX, prevPy, midX, py, x, py)
                                    primaryFillPath.cubicTo(midX, prevPy, midX, py, x, py)

                                    if (secondaryValueOf != null) {
                                        val sy = valueToY(
                                            secondaryValueOf(pt),
                                            safeYMax,
                                            verticalPad,
                                            usableHeight
                                        )
                                        secondaryLinePath.cubicTo(midX, prevSy, midX, sy, x, sy)
                                        prevSy = sy
                                    }
                                    prevX = x
                                    prevPy = py
                                }

                                primaryFillPath.lineTo(size.width, plotBottom)
                                primaryFillPath.close()

                                drawPath(path = primaryFillPath, brush = fillBrush)

                                if (secondaryValueOf != null) {
                                    drawPath(
                                        path = secondaryLinePath,
                                        color = secondaryColor,
                                        style = secondaryStroke
                                    )
                                }

                                drawPath(
                                    path = primaryLinePath,
                                    color = ChartViolet,
                                    style = primaryStroke
                                )
                            }

                            val sel = activeIndex
                            if (sel != null) {
                                val selPoint = points[sel]
                                val selX = if (count == 1) {
                                    size.width * 0.5f
                                } else {
                                    (sel.toFloat() / (count - 1).toFloat()) * size.width
                                }
                                val selPy = valueToY(
                                    primaryValueOf(selPoint),
                                    safeYMax,
                                    verticalPad,
                                    usableHeight
                                )

                                drawLine(
                                    color = ChartHairline,
                                    start = Offset(selX, verticalPad),
                                    end = Offset(selX, plotBottom),
                                    strokeWidth = hairlineStrokePx
                                )

                                if (secondaryValueOf != null) {
                                    val selSy = valueToY(
                                        secondaryValueOf(selPoint),
                                        safeYMax,
                                        verticalPad,
                                        usableHeight
                                    )
                                    drawCircle(
                                        color = ChartCardBg,
                                        radius = dotRadiusPx + 1f,
                                        center = Offset(selX, selSy)
                                    )
                                    drawCircle(
                                        color = secondaryColor,
                                        radius = dotRadiusPx,
                                        center = Offset(selX, selSy)
                                    )
                                }

                                drawCircle(
                                    color = ChartCardBg,
                                    radius = dotRadiusPx + 1.5f,
                                    center = Offset(selX, selPy)
                                )
                                drawCircle(
                                    color = ChartViolet,
                                    radius = dotRadiusPx,
                                    center = Offset(selX, selPy)
                                )
                                drawCircle(
                                    color = ChartTextPrimary,
                                    radius = dotInnerPx,
                                    center = Offset(selX, selPy)
                                )
                            }
                        }
                    }
            ) {
                if (points.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat — tekan MUAT ULANG atau aktifkan Live 10 dtk",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 8.dp)
                    )
                } else if (activeIndex != null) {
                    val selPoint = points[activeIndex]
                    val anchorFraction = if (points.size == 1) {
                        0.5f
                    } else {
                        activeIndex.toFloat() / (points.size - 1).toFloat()
                    }
                    val lines = tooltipLinesOf(selPoint)
                    ChartFloatingTooltipOverlay(
                        anchorFraction = anchorFraction,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(ChartTooltipBg)
                                .border(1.dp, ChartTooltipBorder, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = selPoint.fullTime.ifBlank { selPoint.label.ifBlank { "-" } },
                                color = ChartTextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                            for (i in lines.indices) {
                                val line = lines[i]
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(line.color)
                                    )
                                    Text(
                                        text = line.text,
                                        color = ChartTextPrimary,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.sp,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // X-axis time labels (HH:mm)
        if (points.isNotEmpty()) {
            val xLabels = remember(points) { buildTimeAxisLabels(points) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 44.dp),
                horizontalArrangement = if (xLabels.size <= 1) {
                    Arrangement.Center
                } else {
                    Arrangement.SpaceBetween
                }
            ) {
                for (i in xLabels.indices) {
                    Text(
                        text = xLabels[i],
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ChartFloatingTooltipOverlay(
    anchorFraction: Float,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Layout(
        content = content,
        modifier = modifier
    ) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeable = measurables.firstOrNull()?.measure(childConstraints)
        layout(constraints.maxWidth, constraints.maxHeight) {
            if (placeable != null) {
                val targetCenterX = (constraints.maxWidth * anchorFraction.coerceIn(0f, 1f)).roundToInt()
                val maxX = (constraints.maxWidth - placeable.width).coerceAtLeast(0)
                val x = (targetCenterX - placeable.width / 2).coerceIn(0, maxX)
                placeable.placeRelative(x = x, y = 4)
            }
        }
    }
}

@Composable
private fun RamSegmentLegend(
    dotColor: Color,
    label: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            color = ChartTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun RamProcessBreakdownRow(
    entry: ServerRamProcessEntry,
    maxProcessRssMb: Float
) {
    val barFraction = (entry.rssMb / maxProcessRssMb.coerceAtLeast(1f)).coerceIn(0.03f, 1f)
    val cmdDisplay = entry.cmd.trim().ifBlank { entry.name.trim() }
    val userTag = entry.user.trim()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(5.dp))
            .background(RamTrackBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.pid.toString(),
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp
                )
                Text(
                    text = entry.name.ifBlank { "-" },
                    color = ChartTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (userTag.isNotEmpty()) {
                    Text(
                        text = userTag,
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${formatDecimals(entry.rssMb, 1)} MB · ${formatDecimals(entry.memPct, 1)}%",
                color = ChartViolet,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                maxLines = 1
            )
        }

        if (cmdDisplay.isNotEmpty()) {
            Text(
                text = cmdDisplay,
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ChartCardBg)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(barFraction)
                    .fillMaxHeight()
                    .background(ProcessBarBrush)
            )
        }
    }
}

internal fun mapXToPointIndex(x: Float, width: Float, pointCount: Int): Int {
    if (pointCount <= 1 || width <= 0f) return 0
    val fraction = (x / width).coerceIn(0f, 1f)
    return (fraction * (pointCount - 1)).roundToInt().coerceIn(0, pointCount - 1)
}

internal fun valueToY(
    value: Float,
    yMax: Float,
    verticalPad: Float,
    usableHeight: Float
): Float {
    val norm = (value / yMax.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
    return verticalPad + usableHeight * (1f - norm)
}

internal fun buildTimeAxisLabels(points: List<ServerHistoryPoint>): List<String> {
    if (points.isEmpty()) return emptyList()
    if (points.size == 1) {
        return listOf(points[0].label.ifBlank { points[0].fullTime })
    }
    if (points.size <= 4) {
        return listOf(
            points.first().label,
            points[points.size / 2].label,
            points.last().label
        )
    }
    val idx1 = points.lastIndex / 3
    val idx2 = (points.lastIndex * 2) / 3
    return listOf(
        points.first().label,
        points[idx1].label,
        points[idx2].label,
        points.last().label
    )
}

internal fun computeNiceLoadCeiling(maxVal: Float): Float {
    val safe = (maxVal * 1.2f).coerceAtLeast(0.5f)
    return when {
        safe <= 0.5f -> 0.5f
        safe <= 1.0f -> 1.0f
        safe <= 2.0f -> 2.0f
        safe <= 4.0f -> 4.0f
        safe <= 8.0f -> 8.0f
        else -> ceil(safe)
    }
}

internal fun computeNiceBytesCeiling(maxBps: Float): Float {
    val safe = (maxBps * 1.2f).coerceAtLeast(1024f)
    val steps = floatArrayOf(
        1024f,
        4f * 1024f,
        16f * 1024f,
        64f * 1024f,
        256f * 1024f,
        512f * 1024f,
        1024f * 1024f,
        2f * 1024f * 1024f,
        5f * 1024f * 1024f,
        10f * 1024f * 1024f,
        25f * 1024f * 1024f,
        50f * 1024f * 1024f,
        100f * 1024f * 1024f
    )
    for (i in steps.indices) {
        if (safe <= steps[i]) return steps[i]
    }
    return ceil(safe / (10f * 1024f * 1024f)) * (10f * 1024f * 1024f)
}

internal fun formatDecimals(value: Float, decimals: Int): String {
    val safe = if (value.isFinite() && value > 0f) value else 0f
    return String.format(Locale.US, "%.${decimals}f", safe)
}

internal fun formatCompactUptime(uptimeSec: Long): String {
    val safeSec = uptimeSec.coerceAtLeast(0L)
    val days = safeSec / 86_400L
    val hours = (safeSec % 86_400L) / 3_600L
    val minutes = (safeSec % 3_600L) / 60L
    return when {
        days > 0L -> "${days}h ${hours}j ${minutes}m"
        hours > 0L -> "${hours}j ${minutes}m"
        else -> "${minutes}m"
    }
}
