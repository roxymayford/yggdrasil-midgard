package com.roxymayford.roxterm.ui.settings.hub

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.roxymayford.roxterm.ui.theme.RoxPixelDisplayFamily
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

private val ChartCardBg = Color(0xFF14121B)
private val ChartCardBorder = Color(0xFF2A2638)
private val ChartGridLine = Color(0xFF262234)
private val ChartViolet = Color(0xFF9C6BFF)
private val ChartVioletPeak = Color(0x559C6BFF)
private val ChartVioletAreaTop = Color(0x4A9C6BFF)
private val ChartCyan = Color(0xFF22B8FF)
private val ChartCyanAreaTop = Color(0x2E22B8FF)
private val ChartTextPrimary = Color(0xFFF3F4F6)
private val ChartTextMuted = Color(0xFF9CA3AF)
private val ChartTooltipBg = Color(0xF51E1A2D)
private val ChartTooltipBorder = Color(0xFF5D4E88)
private val ChartHairline = Color(0xB3E2E8F0)
private val ChartBarTrack = Color(0xFF221E2E)
private val ChartSelectedRing = Color(0xFFD9C7FF)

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
 * Ringkasan agregat rentang penuh metrik CPU (`Sekarang`, `Rata-rata`, dan `Puncak`).
 */
internal data class CpuRangeSummary(
    val currentPct: Float,
    val averagePct: Float,
    val peakPct: Float
)

/**
 * Satu batang agregat waktu untuk grafik batang ujung bulat CPU (periode kosong memiliki `hasData = false`).
 */
internal data class CpuBarBucket(
    val startTs: Long,
    val endTs: Long,
    val label: String,
    val fullRangeLabel: String,
    val avgPct: Float,
    val peakPct: Float,
    val sampleCount: Int,
    val hasData: Boolean
)

/**
 * Ringkasan half-gauge Memori dengan `freeMb = (totalMb - usedMb).coerceAtLeast(0L)`.
 */
internal data class MemoryGaugeSummary(
    val usedPct: Float,
    val usedMb: Long,
    val freeMb: Long,
    val cachedBufMb: Long,
    val totalMb: Long
)

/**
 * Satu baris teks & warna titik pada tooltip mengambang grafik metrik server.
 */
private data class ChartTooltipLine(
    val text: String,
    val color: Color
)

/**
 * Satu titik yang telah diproyeksikan berdasarkan **timestamp asli** (`xFrac` dalam `0f..1f`).
 */
internal data class TimestampChartSample(
    val pointIndex: Int,
    val point: ServerHistoryPoint,
    val xFrac: Float,
    val value: Float
)

/**
 * Fungsi matematika murni untuk seluruh chart tab Server (bebas dependensi Android/Compose agar teruji di JVM).
 */
internal object ServerChartMath {

    private const val DEFAULT_CPU_BUCKET_SEC = 900L
    private const val MIN_GAP_THRESHOLD_SEC = 900.0
    private const val GAP_INTERVAL_MULTIPLIER = 2.5

    /**
     * Menghitung ringkasan CPU rentang penuh: `currentPct` dari sampel terbaru (atau nilai live),
     * sedangkan `averagePct` dan `peakPct` adalah agregat nyata dari seluruh [points].
     */
    fun computeCpuRangeSummary(
        points: List<ServerHistoryPoint>,
        fallbackCurrent: Float
    ): CpuRangeSummary {
        val safeFallback = sanitizePercent(fallbackCurrent)
        if (points.isEmpty()) {
            return CpuRangeSummary(
                currentPct = safeFallback,
                averagePct = safeFallback,
                peakPct = safeFallback
            )
        }
        var sumAvg = 0.0
        var maxPeak = 0f
        for (i in points.indices) {
            val pt = points[i]
            val avg = sanitizePercent(pt.cpuAvg)
            val peak = sanitizePercent(pt.cpuPeak).coerceAtLeast(avg)
            sumAvg += avg.toDouble()
            if (peak > maxPeak) maxPeak = peak
        }
        val latest = sanitizePercent(points.last().cpuAvg)
        val rangeAvg = (sumAvg / points.size.toDouble()).toFloat().coerceIn(0f, 100f)
        return CpuRangeSummary(
            currentPct = latest,
            averagePct = rangeAvg,
            peakPct = maxPeak.coerceIn(0f, 100f)
        )
    }

    /**
     * Mengelompokkan sampel CPU ke bucket **15 menit** (`900 dtk`).
     * Bila tidak ada sampel pada sebuah periode, bucket tetap `hasData = false` (dibiarkan kosong, bukan `0%`).
     */
    fun computeCpuBuckets(
        points: List<ServerHistoryPoint>,
        preferredBucketSec: Long = DEFAULT_CPU_BUCKET_SEC,
        maxBuckets: Int = 12
    ): List<CpuBarBucket> {
        if (points.isEmpty()) return emptyList()
        val sorted = points.sortedBy { it.ts }
        val validTs = sorted.all { it.ts > 0L }
        if (!validTs || sorted.size == 1) {
            return sorted.takeLast(maxBuckets).map { pt ->
                val avg = sanitizePercent(pt.cpuAvg)
                val peak = sanitizePercent(pt.cpuPeak).coerceAtLeast(avg)
                val lbl = pt.label.ifBlank { pt.fullTime.ifBlank { "-" } }
                CpuBarBucket(
                    startTs = pt.ts,
                    endTs = pt.ts,
                    label = lbl,
                    fullRangeLabel = pt.fullTime.ifBlank { lbl },
                    avgPct = avg,
                    peakPct = peak,
                    sampleCount = 1,
                    hasData = true
                )
            }
        }

        val minTs = sorted.first().ts
        val maxTs = sorted.last().ts
        val spanSec = (maxTs - minTs).coerceAtLeast(1L)
        val stepSec = when {
            spanSec <= preferredBucketSec * 2L -> {
                val targetSlots = maxOf(2, minOf(maxBuckets, sorted.size))
                maxOf(60L, ((spanSec + targetSlots - 1L) / targetSlots))
            }
            spanSec > preferredBucketSec * maxBuckets -> {
                val minStep = (spanSec + maxBuckets - 1L) / maxBuckets
                maxOf(preferredBucketSec, ((minStep + preferredBucketSec - 1L) / preferredBucketSec) * preferredBucketSec)
            }
            else -> preferredBucketSec
        }

        val startBucket = (minTs / stepSec) * stepSec
        val endBucket = (maxTs / stepSec) * stepSec
        val rawBucketCount = (((endBucket - startBucket) / stepSec).toInt() + 1).coerceIn(1, maxBuckets)
        val firstBucketStart = endBucket - (rawBucketCount - 1L) * stepSec

        val buckets = ArrayList<CpuBarBucket>(rawBucketCount)
        for (idx in 0 until rawBucketCount) {
            val bStart = firstBucketStart + idx * stepSec
            val bEnd = bStart + stepSec
            val isLast = idx == rawBucketCount - 1
            var sumAvg = 0.0
            var maxPeak = 0f
            var count = 0
            var firstLabel = ""
            var firstFull = ""
            for (p in sorted) {
                val inBucket = if (isLast) p.ts in bStart..bEnd else p.ts >= bStart && p.ts < bEnd
                if (inBucket) {
                    if (count == 0) {
                        firstLabel = p.label
                        firstFull = p.fullTime
                    }
                    val a = sanitizePercent(p.cpuAvg)
                    val pk = sanitizePercent(p.cpuPeak).coerceAtLeast(a)
                    sumAvg += a.toDouble()
                    if (pk > maxPeak) maxPeak = pk
                    count += 1
                }
            }
            val lbl = firstLabel.ifBlank { formatEpochShortLabel(bStart) }
            val fullLbl = if (count > 0) {
                "${formatEpochShortLabel(bStart)}–${formatEpochShortLabel(bEnd)}"
            } else {
                "${formatEpochShortLabel(bStart)}–${formatEpochShortLabel(bEnd)} (kosong)"
            }
            buckets.add(
                CpuBarBucket(
                    startTs = bStart,
                    endTs = bEnd,
                    label = lbl,
                    fullRangeLabel = if (firstFull.isNotBlank() && count == 1) firstFull else fullLbl,
                    avgPct = if (count > 0) (sumAvg / count.toDouble()).toFloat().coerceIn(0f, 100f) else 0f,
                    peakPct = if (count > 0) maxPeak.coerceIn(0f, 100f) else 0f,
                    sampleCount = count,
                    hasData = count > 0
                )
            )
        }
        return buckets
    }

    /**
     * Menghitung angka half-gauge Memori di mana `freeMb = (totalMb - usedMb).coerceAtLeast(0L)`.
     */
    fun computeMemorySummary(
        res: ServerResourceMetrics,
        history: List<ServerHistoryPoint>
    ): MemoryGaugeSummary {
        val total = res.memTotalMb.coerceAtLeast(0L)
        val used = if (total > 0L) res.memUsedMb.coerceIn(0L, total) else res.memUsedMb.coerceAtLeast(0L)
        val free = (total - used).coerceAtLeast(0L)
        val cachedBuf = (res.memCachedMb + res.memBuffersMb).coerceAtLeast(0L)
        val fallbackPct = if (total > 0L) (used.toFloat() * 100f / total.toFloat()) else 0f
        val pct = sanitizePercent(history.lastOrNull()?.memPct ?: fallbackPct)
        return MemoryGaugeSummary(
            usedPct = pct,
            usedMb = used,
            freeMb = free,
            cachedBufMb = cachedBuf,
            totalMb = total
        )
    }

    /**
     * Memecah deret [points] menjadi segmen garis lurus terpisah berdasarkan **timestamp asli**,
     * sehingga jeda data (`dt > max(medianInterval * 2.5, 900s)`) tampil sebagai jeda kosong nyata.
     */
    fun buildTimestampSegments(
        points: List<ServerHistoryPoint>,
        valueOf: (ServerHistoryPoint) -> Float
    ): List<List<TimestampChartSample>> {
        if (points.isEmpty()) return emptyList()
        if (points.size == 1) {
            val pt = points[0]
            return listOf(listOf(TimestampChartSample(0, pt, 0.5f, sanitizeNonNegative(valueOf(pt)))))
        }

        val hasValidTimestamps = points.all { it.ts > 0L } && points.last().ts > points.first().ts
        val minTs = if (hasValidTimestamps) points.first().ts else 0L
        val spanTs = if (hasValidTimestamps) (points.last().ts - minTs).coerceAtLeast(1L) else (points.size - 1).toLong()

        val gapThresholdSec = if (hasValidTimestamps) {
            val deltas = ArrayList<Long>(points.size - 1)
            for (i in 1 until points.size) {
                val d = points[i].ts - points[i - 1].ts
                if (d > 0L) deltas.add(d)
            }
            if (deltas.isEmpty()) {
                MIN_GAP_THRESHOLD_SEC
            } else {
                deltas.sort()
                val median = deltas[deltas.size / 2].toDouble()
                maxOf(median * GAP_INTERVAL_MULTIPLIER, MIN_GAP_THRESHOLD_SEC)
            }
        } else {
            Double.MAX_VALUE
        }

        val segments = ArrayList<List<TimestampChartSample>>()
        var current = ArrayList<TimestampChartSample>()

        for (i in points.indices) {
            val pt = points[i]
            val xFrac = if (hasValidTimestamps) {
                ((pt.ts - minTs).toDouble() / spanTs.toDouble()).toFloat().coerceIn(0f, 1f)
            } else {
                (i.toFloat() / (points.size - 1).toFloat()).coerceIn(0f, 1f)
            }
            if (i > 0 && hasValidTimestamps) {
                val dt = (pt.ts - points[i - 1].ts).toDouble()
                if (dt > gapThresholdSec && current.isNotEmpty()) {
                    segments.add(current)
                    current = ArrayList()
                }
            }
            current.add(TimestampChartSample(i, pt, xFrac, sanitizeNonNegative(valueOf(pt))))
        }
        if (current.isNotEmpty()) {
            segments.add(current)
        }
        return segments
    }

    /**
     * Mencari indeks sampel terdekat pada sumbu X berdasarkan posisi ketuk `touchFrac`.
     */
    fun findNearestSampleIndex(
        segments: List<List<TimestampChartSample>>,
        touchFrac: Float
    ): Int? {
        val target = touchFrac.coerceIn(0f, 1f)
        var bestIdx: Int? = null
        var bestDist = Float.MAX_VALUE
        for (s in segments.indices) {
            val seg = segments[s]
            for (i in seg.indices) {
                val sample = seg[i]
                val d = abs(sample.xFrac - target)
                if (d < bestDist) {
                    bestDist = d
                    bestIdx = sample.pointIndex
                }
            }
        }
        return bestIdx
    }

    /**
     * Menghitung posisi tooltip `(x, y)` di dalam kanvas grafik agar **tidak pernah menutupi** titik/batang yang dipilih.
     */
    fun computeTooltipPlacement(
        anchorX: Int,
        anchorY: Int,
        plotW: Int,
        plotH: Int,
        tipW: Int,
        tipH: Int,
        gapPx: Int = 10
    ): Pair<Int, Int> {
        val maxX = (plotW - tipW).coerceAtLeast(0)
        val maxY = (plotH - tipH).coerceAtLeast(0)

        // Coba tempatkan di kanan atau kiri titik agar titik yang dipilih selalu terlihat jelas.
        val fitsRight = anchorX + gapPx + tipW <= plotW
        val fitsLeft = anchorX - gapPx - tipW >= 0
        val x = when {
            anchorX <= plotW / 2 && fitsRight -> anchorX + gapPx
            anchorX > plotW / 2 && fitsLeft -> anchorX - gapPx - tipW
            fitsRight -> anchorX + gapPx
            fitsLeft -> anchorX - gapPx - tipW
            else -> (anchorX - tipW / 2).coerceIn(0, maxX)
        }

        // Bila tidak ada ruang kiri/kanan, geser vertikal ke atas atau bawah titik.
        val horizontalClears = (x >= anchorX + gapPx) || (x + tipW <= anchorX - gapPx)
        val y = if (horizontalClears) {
            (anchorY - tipH / 2).coerceIn(0, maxY)
        } else {
            val aboveY = anchorY - tipH - gapPx
            val belowY = anchorY + gapPx
            when {
                aboveY >= 0 -> aboveY
                belowY <= maxY -> belowY
                else -> 0
            }
        }
        return x to y
    }

    private fun sanitizePercent(v: Float): Float = if (v.isFinite()) v.coerceIn(0f, 100f) else 0f

    private fun sanitizeNonNegative(v: Float): Float = if (v.isFinite() && v > 0f) v else 0f

    private fun formatEpochShortLabel(epochSec: Long): String {
        val secInDay = ((epochSec % 86_400L) + 86_400L) % 86_400L
        val hh = (secInDay / 3_600L).toInt()
        val mm = ((secInDay % 3_600L) / 60L).toInt()
        return String.format(Locale.US, "%02d:%02d", hh, mm)
    }
}

/**
 * Kumpulan kartu grafik pemantauan server bergaya gelap-ungu dengan tata letak `boardui.com`:
 * 1. **CPU**: Rounded-top vertical bar chart per 15 menit (kosong = jeda, bukan 0%) + tile Rata-rata & Puncak rentang penuh.
 * 2. **Memori**: Half gauge 180° dengan % terpakai di tengah + tile Terpakai/Kosong + area chart riwayat pendek.
 * 3. **Load**: Area chart garis lurus berbasis timestamp + tile 1m, 5m, 15m.
 * 4. **Disk & Jaringan**: Area chart garis lurus berbasis timestamp dengan jeda data & tooltip anti-tutup.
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
                .clip(RoundedCornerShape(10.dp))
                .background(ChartCardBg)
                .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "GRAFIK METRIK SERVER",
                color = ChartTextPrimary,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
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

        // 1. CPU: Rounded-top bar chart (15m buckets, empty = blank, full-range avg/peak tiles)
        CpuRoundedBarChartCard(
            cpuCores = res.cpuCores,
            liveCpuPct = res.cpuPercent,
            history = history
        )

        // 2. Memori: Half gauge 180° + Terpakai/Kosong tiles + compact straight-line history area chart
        MemoryGaugeAndHistoryCard(
            resources = res,
            history = history
        )

        // 3. Load: Straight-line area chart + 1m / 5m / 15m tiles below
        val maxLoadInHistory = history.maxOfOrNull { it.load1 } ?: 0f
        val loadYMax = computeNiceLoadCeiling(maxOf(maxLoadInHistory, res.load1))
        TimestampAreaChartCard(
            title = "Load rata-rata",
            headerValue = formatDecimals(latestPoint?.load1 ?: res.load1, 2),
            subtitle = "${res.cpuCores} core",
            points = history,
            yMax = loadYMax,
            yTickFormatter = { tick ->
                if (loadYMax <= 2.5f) formatDecimals(tick, 2) else formatDecimals(tick, 1)
            },
            primaryValueOf = { it.load1 },
            chartHeightDp = 128,
            tooltipLinesOf = { pt ->
                listOf(ChartTooltipLine("Load 1m: ${formatDecimals(pt.load1, 2)}", ChartViolet))
            },
            footerContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricStatTile(
                        dotColor = ChartViolet,
                        label = "1m",
                        value = formatDecimals(res.load1, 2),
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatTile(
                        dotColor = ChartCyan,
                        label = "5m",
                        value = formatDecimals(res.load5, 2),
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatTile(
                        dotColor = RamAvailableSlate,
                        label = "15m",
                        value = formatDecimals(res.load15, 2),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        )

        // 4. Pemakaian disk
        val fallbackDiskPct = if (res.diskTotalGb > 0f) {
            (res.diskUsedGb * 100f / res.diskTotalGb).coerceIn(0f, 100f)
        } else {
            0f
        }
        val diskPct = latestPoint?.diskPct ?: fallbackDiskPct
        val diskFreeGb = (res.diskTotalGb - res.diskUsedGb).coerceAtLeast(0f)
        TimestampAreaChartCard(
            title = "Pemakaian disk",
            headerValue = "${formatDecimals(diskPct, 1)}%",
            subtitle = "Partisi /",
            points = history,
            yMax = 100f,
            yTickFormatter = { tick -> "${tick.roundToInt()}%" },
            primaryValueOf = { it.diskPct },
            chartHeightDp = 116,
            tooltipLinesOf = { pt ->
                listOf(ChartTooltipLine("Disk /: ${formatDecimals(pt.diskPct, 1)}%", ChartViolet))
            },
            footerContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricStatTile(
                        dotColor = ChartViolet,
                        label = "Terpakai",
                        value = "${formatDecimals(res.diskUsedGb, 1)} GB",
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatTile(
                        dotColor = RamAvailableSlate,
                        label = "Kosong",
                        value = "${formatDecimals(diskFreeGb, 1)} GB",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        )

        // 5. Jaringan
        val rxBps = latestPoint?.netRxBps ?: res.netRxBps
        val txBps = latestPoint?.netTxBps ?: res.netTxBps
        val maxNetHistory = history.maxOfOrNull { maxOf(it.netRxBps, it.netTxBps) } ?: 0f
        val netYMax = computeNiceBytesCeiling(maxOf(maxNetHistory, rxBps, txBps))
        TimestampAreaChartCard(
            title = "Jaringan",
            headerValue = ServerMetricFormatter.formatRateBps(rxBps),
            subtitle = "Delta/dtk",
            points = history,
            yMax = netYMax,
            yTickFormatter = { tick -> ServerMetricFormatter.formatAxisBytes(tick) },
            primaryValueOf = { it.netRxBps },
            secondaryValueOf = { it.netTxBps },
            secondaryColor = ChartCyan,
            chartHeightDp = 118,
            tooltipLinesOf = { pt ->
                listOf(
                    ChartTooltipLine("Masuk: ${ServerMetricFormatter.formatRateBps(pt.netRxBps)}", ChartViolet),
                    ChartTooltipLine("Keluar: ${ServerMetricFormatter.formatRateBps(pt.netTxBps)}", ChartCyan)
                )
            },
            footerContent = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MetricStatTile(
                        dotColor = ChartViolet,
                        label = "Masuk",
                        value = ServerMetricFormatter.formatRateBps(rxBps),
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatTile(
                        dotColor = ChartCyan,
                        label = "Keluar",
                        value = ServerMetricFormatter.formatRateBps(txBps),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        )
    }
}

@Composable
private fun CpuRoundedBarChartCard(
    cpuCores: Int,
    liveCpuPct: Float,
    history: List<ServerHistoryPoint>
) {
    val summary = remember(history, liveCpuPct) {
        ServerChartMath.computeCpuRangeSummary(history, liveCpuPct)
    }
    val buckets = remember(history) {
        ServerChartMath.computeCpuBuckets(history, preferredBucketSec = 900L, maxBuckets = 12)
    }
    var selectedBucketIdx by remember { mutableStateOf<Int?>(null) }
    val activeIdx = selectedBucketIdx?.takeIf { idx ->
        idx in buckets.indices && buckets[idx].hasData
    }
    val latestBuckets by rememberUpdatedState(buckets)
    val latestActiveIdx by rememberUpdatedState(activeIdx)
    val gridDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f) }
    val yLabels = remember { listOf("100%", "75%", "50%", "25%", "0%") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header: "Pemakaian CPU" + "Sekarang X%"
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = "Pemakaian CPU",
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Sekarang ${formatDecimals(summary.currentPct, 1)}%",
                    color = ChartTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "$cpuCores core · 15m",
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(RamTrackBg)
                    .border(1.dp, ChartCardBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        // Y-axis aligned with horizontal grid + Rounded-top bars
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlignedYAxisLabels(
                labels = yLabels,
                verticalPadDp = 6f,
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val list = latestBuckets
                            if (list.isEmpty() || size.width <= 0) return@detectTapGestures
                            val idx = ((offset.x / size.width.toFloat()) * list.size)
                                .toInt()
                                .coerceIn(0, list.lastIndex)
                            selectedBucketIdx = when {
                                !list[idx].hasData -> null
                                latestActiveIdx == idx -> null
                                else -> idx
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                val list = latestBuckets
                                if (list.isEmpty() || size.width <= 0) return@detectHorizontalDragGestures
                                val idx = ((offset.x / size.width.toFloat()) * list.size)
                                    .toInt()
                                    .coerceIn(0, list.lastIndex)
                                selectedBucketIdx = if (list[idx].hasData) idx else null
                            },
                            onHorizontalDrag = { change, _ ->
                                val list = latestBuckets
                                if (list.isEmpty() || size.width <= 0) return@detectHorizontalDragGestures
                                change.consume()
                                val idx = ((change.position.x / size.width.toFloat()) * list.size)
                                    .toInt()
                                    .coerceIn(0, list.lastIndex)
                                selectedBucketIdx = if (list[idx].hasData) idx else null
                            }
                        )
                    }
                    .drawWithCache {
                        val vPad = 6.dp.toPx()
                        val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)
                        val gridStroke = 1.dp.toPx()
                        val selStroke = Stroke(width = 1.5.dp.toPx())

                        onDrawBehind {
                            for (g in 0 until GRID_LINE_COUNT) {
                                val gy = vPad + (g.toFloat() / (GRID_LINE_COUNT - 1).toFloat()) * usableH
                                drawLine(
                                    color = ChartGridLine,
                                    start = Offset(0f, gy),
                                    end = Offset(size.width, gy),
                                    strokeWidth = gridStroke,
                                    pathEffect = gridDashEffect
                                )
                            }
                            if (buckets.isEmpty()) return@onDrawBehind

                            val n = buckets.size
                            val slotW = size.width / n.toFloat()
                            val barW = (slotW * 0.64f).coerceIn(5.dp.toPx(), 24.dp.toPx())
                            val radius = CornerRadius(barW * 0.42f, barW * 0.42f)

                            for (i in 0 until n) {
                                val b = buckets[i]
                                val bx = i * slotW + (slotW - barW) * 0.5f

                                // Latar batang abu gelap = 100% kapasitas. Periode kosong tetap kosong (tanpa bar 0%).
                                drawRoundRect(
                                    color = ChartBarTrack,
                                    topLeft = Offset(bx, vPad),
                                    size = Size(barW, usableH),
                                    cornerRadius = radius
                                )
                                if (!b.hasData) continue

                                val peakFrac = (b.peakPct / 100f).coerceIn(0f, 1f)
                                val avgFrac = (b.avgPct / 100f).coerceIn(0f, 1f)
                                val peakH = (peakFrac * usableH).coerceAtLeast(if (b.peakPct > 0f) 3.dp.toPx() else 0f)
                                val avgH = (avgFrac * usableH).coerceAtLeast(if (b.avgPct > 0f) 3.dp.toPx() else 0f)

                                if (peakH > 0f) {
                                    drawRoundRect(
                                        color = ChartVioletPeak,
                                        topLeft = Offset(bx, vPad + usableH - peakH),
                                        size = Size(barW, peakH),
                                        cornerRadius = radius
                                    )
                                }
                                if (avgH > 0f) {
                                    drawRoundRect(
                                        color = ChartViolet,
                                        topLeft = Offset(bx, vPad + usableH - avgH),
                                        size = Size(barW, avgH),
                                        cornerRadius = radius
                                    )
                                }
                                if (activeIdx == i) {
                                    drawRoundRect(
                                        color = ChartSelectedRing,
                                        topLeft = Offset(bx, vPad),
                                        size = Size(barW, usableH),
                                        cornerRadius = radius,
                                        style = selStroke
                                    )
                                }
                            }
                        }
                    }
            ) {
                if (buckets.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat CPU",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (activeIdx != null) {
                    val b = buckets[activeIdx]
                    val anchorXFrac = (activeIdx + 0.5f) / buckets.size.toFloat()
                    val anchorYFrac = (1f - (b.peakPct / 100f).coerceIn(0.15f, 0.9f)).coerceIn(0.12f, 0.85f)
                    ChartNonCoveringTooltipOverlay(
                        anchorXFrac = anchorXFrac,
                        anchorYFrac = anchorYFrac,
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
                                text = b.fullRangeLabel,
                                color = ChartTextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                            TooltipLineRow("Avg: ${formatDecimals(b.avgPct, 1)}%", ChartViolet)
                            TooltipLineRow("Peak: ${formatDecimals(b.peakPct, 1)}%", ChartVioletPeak)
                        }
                    }
                }
            }
        }

        // X-axis labels aligned to bucket range
        if (buckets.isNotEmpty()) {
            val xLabels = remember(buckets) {
                when {
                    buckets.size == 1 -> listOf(buckets[0].label)
                    buckets.size <= 3 -> buckets.map { it.label }
                    else -> listOf(
                        buckets.first().label,
                        buckets[buckets.size / 2].label,
                        buckets.last().label
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 40.dp),
                horizontalArrangement = if (xLabels.size <= 1) Arrangement.Center else Arrangement.SpaceBetween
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

        // Bottom tiles: true range-wide Rata-rata & Puncak
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MetricStatTile(
                dotColor = ChartViolet,
                label = "Rata-rata",
                value = "${formatDecimals(summary.averagePct, 1)}%",
                modifier = Modifier.weight(1f)
            )
            MetricStatTile(
                dotColor = ChartVioletPeak,
                label = "Puncak",
                value = "${formatDecimals(summary.peakPct, 1)}%",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun MemoryGaugeAndHistoryCard(
    resources: ServerResourceMetrics,
    history: List<ServerHistoryPoint>
) {
    val mem = remember(resources, history) {
        ServerChartMath.computeMemorySummary(resources, history)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Pemakaian memori",
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1
            )
            Text(
                text = "Total ${mem.totalMb} MB",
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1
            )
        }

        // 180° Speedometer-style half gauge with centered %
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(108.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            val usedFrac = if (mem.totalMb > 0L) {
                (mem.usedMb.toFloat() / mem.totalMb.toFloat()).coerceIn(0f, 1f)
            } else {
                (mem.usedPct / 100f).coerceIn(0f, 1f)
            }
            val cacheFrac = if (mem.totalMb > 0L) {
                (mem.cachedBufMb.toFloat() / mem.totalMb.toFloat())
                    .coerceIn(0f, (1f - usedFrac).coerceAtLeast(0f))
            } else {
                0f
            }

            Canvas(
                modifier = Modifier
                    .width(206.dp)
                    .height(104.dp)
            ) {
                val strokeW = 16.dp.toPx()
                val arcSize = Size(size.width - strokeW, (size.width - strokeW))
                val arcTopLeft = Offset(strokeW * 0.5f, strokeW * 0.5f)
                val roundStroke = Stroke(width = strokeW, cap = StrokeCap.Round)

                // Track 180°
                drawArc(
                    color = ChartBarTrack,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = roundStroke
                )
                // Cache+Buf cyan segment
                if (cacheFrac > 0.01f) {
                    val gap = if (usedFrac > 0.01f) 4f else 0f
                    val startAngle = 180f + usedFrac * 180f + gap
                    val sweep = (cacheFrac * 180f - gap).coerceAtLeast(1f)
                    if (startAngle + sweep <= 360f) {
                        drawArc(
                            color = ChartCyan,
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = arcTopLeft,
                            size = arcSize,
                            style = roundStroke
                        )
                    }
                }
                // Used violet segment
                if (usedFrac > 0.005f) {
                    drawArc(
                        color = ChartViolet,
                        startAngle = 180f,
                        sweepAngle = (usedFrac * 180f).coerceAtLeast(2f),
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = roundStroke
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(
                    text = "${formatDecimals(mem.usedPct, 0)}%",
                    color = ChartTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp,
                    maxLines = 1
                )
                Text(
                    text = "Terpakai",
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1
                )
            }
        }

        // Tiles: Terpakai X MB & Kosong Y MB (Y = total - X)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MetricStatTile(
                dotColor = ChartViolet,
                label = "Terpakai",
                value = "${mem.usedMb} MB",
                modifier = Modifier.weight(1f)
            )
            MetricStatTile(
                dotColor = RamAvailableSlate,
                label = "Kosong",
                value = "${mem.freeMb} MB",
                modifier = Modifier.weight(1f)
            )
        }

        // Compact straight-line timestamp history area chart below
        TimestampAreaPlot(
            points = history,
            yMax = 100f,
            yTickFormatter = { tick -> "${tick.roundToInt()}%" },
            primaryValueOf = { it.memPct },
            chartHeightDp = 90,
            tooltipLinesOf = { pt ->
                listOf(ChartTooltipLine("Memori: ${formatDecimals(pt.memPct, 1)}%", ChartViolet))
            }
        )
    }
}

@Composable
private fun TimestampAreaChartCard(
    title: String,
    headerValue: String,
    subtitle: String,
    points: List<ServerHistoryPoint>,
    yMax: Float,
    yTickFormatter: (Float) -> String,
    primaryValueOf: (ServerHistoryPoint) -> Float,
    secondaryValueOf: ((ServerHistoryPoint) -> Float)? = null,
    secondaryColor: Color = ChartCyan,
    chartHeightDp: Int = 122,
    tooltipLinesOf: (ServerHistoryPoint) -> List<ChartTooltipLine>,
    footerContent: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = headerValue,
                    color = ChartTextPrimary,
                    fontFamily = RoxPixelDisplayFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitle,
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(RamTrackBg)
                    .border(1.dp, ChartCardBorder, RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }

        TimestampAreaPlot(
            points = points,
            yMax = yMax,
            yTickFormatter = yTickFormatter,
            primaryValueOf = primaryValueOf,
            secondaryValueOf = secondaryValueOf,
            secondaryColor = secondaryColor,
            chartHeightDp = chartHeightDp,
            tooltipLinesOf = tooltipLinesOf
        )

        if (footerContent != null) {
            footerContent()
        }
    }
}

@Composable
private fun TimestampAreaPlot(
    points: List<ServerHistoryPoint>,
    yMax: Float,
    yTickFormatter: (Float) -> String,
    primaryValueOf: (ServerHistoryPoint) -> Float,
    secondaryValueOf: ((ServerHistoryPoint) -> Float)? = null,
    secondaryColor: Color = ChartCyan,
    chartHeightDp: Int,
    tooltipLinesOf: (ServerHistoryPoint) -> List<ChartTooltipLine>
) {
    val primarySegments = remember(points, primaryValueOf) {
        ServerChartMath.buildTimestampSegments(points, primaryValueOf)
    }
    val secondarySegments = remember(points, secondaryValueOf) {
        if (secondaryValueOf != null) {
            ServerChartMath.buildTimestampSegments(points, secondaryValueOf)
        } else {
            emptyList()
        }
    }
    var selectedIdx by remember { mutableStateOf<Int?>(null) }
    val activeSample = remember(primarySegments, selectedIdx) {
        val target = selectedIdx ?: return@remember null
        primarySegments.firstNotNullOfOrNull { seg -> seg.firstOrNull { it.pointIndex == target } }
    }
    val latestSegments by rememberUpdatedState(primarySegments)
    val latestSelected by rememberUpdatedState(activeSample?.pointIndex)

    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val secLinePath = remember { Path() }
    val secFillPath = remember { Path() }
    val gridDashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f) }

    val safeYMax = yMax.coerceAtLeast(0.001f)
    val yLabels = remember(safeYMax, yTickFormatter) {
        List(GRID_LINE_COUNT) { idx ->
            val ratio = (GRID_LINE_COUNT - 1 - idx).toFloat() / (GRID_LINE_COUNT - 1).toFloat()
            yTickFormatter(safeYMax * ratio)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeightDp.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlignedYAxisLabels(
                labels = yLabels,
                verticalPadDp = 6f,
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            if (size.width <= 0) return@detectTapGestures
                            val idx = ServerChartMath.findNearestSampleIndex(
                                latestSegments,
                                offset.x / size.width.toFloat()
                            )
                            selectedIdx = if (idx == latestSelected) null else idx
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { offset ->
                                if (size.width <= 0) return@detectHorizontalDragGestures
                                selectedIdx = ServerChartMath.findNearestSampleIndex(
                                    latestSegments,
                                    offset.x / size.width.toFloat()
                                )
                            },
                            onHorizontalDrag = { change, _ ->
                                if (size.width <= 0) return@detectHorizontalDragGestures
                                change.consume()
                                selectedIdx = ServerChartMath.findNearestSampleIndex(
                                    latestSegments,
                                    change.position.x / size.width.toFloat()
                                )
                            }
                        )
                    }
                    .drawWithCache {
                        val vPad = 6.dp.toPx()
                        val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)
                        val plotBottom = vPad + usableH
                        val primaryStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
                        val secStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Miter)
                        val gridStroke = 1.dp.toPx()
                        val hairlineStroke = 1.dp.toPx()
                        val dotRadius = 3.8.dp.toPx()
                        val dotInner = 2.dp.toPx()
                        val primaryFill = Brush.verticalGradient(
                            colors = listOf(ChartVioletAreaTop, Color.Transparent),
                            startY = vPad,
                            endY = plotBottom
                        )
                        val secFill = Brush.verticalGradient(
                            colors = listOf(ChartCyanAreaTop, Color.Transparent),
                            startY = vPad,
                            endY = plotBottom
                        )

                        onDrawBehind {
                            for (g in 0 until GRID_LINE_COUNT) {
                                val gy = vPad + (g.toFloat() / (GRID_LINE_COUNT - 1).toFloat()) * usableH
                                drawLine(
                                    color = ChartGridLine,
                                    start = Offset(0f, gy),
                                    end = Offset(size.width, gy),
                                    strokeWidth = gridStroke,
                                    pathEffect = gridDashEffect
                                )
                            }

                            // Secondary series (straight lines with gaps!)
                            for (s in secondarySegments.indices) {
                                val seg = secondarySegments[s]
                                if (seg.isEmpty()) continue
                                if (seg.size == 1) {
                                    val px = seg[0].xFrac * size.width
                                    val py = valueToY(seg[0].value, safeYMax, vPad, usableH)
                                    drawCircle(color = secondaryColor, radius = dotRadius * 0.8f, center = Offset(px, py))
                                } else {
                                    secLinePath.rewind()
                                    secFillPath.rewind()
                                    val x0 = seg[0].xFrac * size.width
                                    val y0 = valueToY(seg[0].value, safeYMax, vPad, usableH)
                                    secLinePath.moveTo(x0, y0)
                                    secFillPath.moveTo(x0, plotBottom)
                                    secFillPath.lineTo(x0, y0)
                                    for (i in 1 until seg.size) {
                                        val xi = seg[i].xFrac * size.width
                                        val yi = valueToY(seg[i].value, safeYMax, vPad, usableH)
                                        secLinePath.lineTo(xi, yi)
                                        secFillPath.lineTo(xi, yi)
                                    }
                                    val xEnd = seg.last().xFrac * size.width
                                    secFillPath.lineTo(xEnd, plotBottom)
                                    secFillPath.close()
                                    drawPath(path = secFillPath, brush = secFill)
                                    drawPath(path = secLinePath, color = secondaryColor, style = secStroke)
                                }
                            }

                            // Primary series (straight lines with gaps!)
                            for (s in primarySegments.indices) {
                                val seg = primarySegments[s]
                                if (seg.isEmpty()) continue
                                if (seg.size == 1) {
                                    val px = seg[0].xFrac * size.width
                                    val py = valueToY(seg[0].value, safeYMax, vPad, usableH)
                                    drawCircle(color = ChartViolet, radius = dotRadius, center = Offset(px, py))
                                } else {
                                    linePath.rewind()
                                    fillPath.rewind()
                                    val x0 = seg[0].xFrac * size.width
                                    val y0 = valueToY(seg[0].value, safeYMax, vPad, usableH)
                                    linePath.moveTo(x0, y0)
                                    fillPath.moveTo(x0, plotBottom)
                                    fillPath.lineTo(x0, y0)
                                    for (i in 1 until seg.size) {
                                        val xi = seg[i].xFrac * size.width
                                        val yi = valueToY(seg[i].value, safeYMax, vPad, usableH)
                                        linePath.lineTo(xi, yi)
                                        fillPath.lineTo(xi, yi)
                                    }
                                    val xEnd = seg.last().xFrac * size.width
                                    fillPath.lineTo(xEnd, plotBottom)
                                    fillPath.close()
                                    drawPath(path = fillPath, brush = primaryFill)
                                    drawPath(path = linePath, color = ChartViolet, style = primaryStroke)
                                }
                            }

                            val sel = activeSample
                            if (sel != null) {
                                val sx = sel.xFrac * size.width
                                val sy = valueToY(sel.value, safeYMax, vPad, usableH)
                                drawLine(
                                    color = ChartHairline,
                                    start = Offset(sx, vPad),
                                    end = Offset(sx, plotBottom),
                                    strokeWidth = hairlineStroke
                                )
                                drawCircle(color = ChartCardBg, radius = dotRadius + 1.5f, center = Offset(sx, sy))
                                drawCircle(color = ChartViolet, radius = dotRadius, center = Offset(sx, sy))
                                drawCircle(color = ChartTextPrimary, radius = dotInner, center = Offset(sx, sy))
                            }
                        }
                    }
            ) {
                if (points.isEmpty()) {
                    Text(
                        text = "Belum ada riwayat",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                } else if (activeSample != null) {
                    val lines = tooltipLinesOf(activeSample.point)
                    val anchorYFrac = (1f - (activeSample.value / safeYMax).coerceIn(0f, 1f))
                    ChartNonCoveringTooltipOverlay(
                        anchorXFrac = activeSample.xFrac,
                        anchorYFrac = anchorYFrac,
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
                                text = activeSample.point.fullTime.ifBlank {
                                    activeSample.point.label.ifBlank { "-" }
                                },
                                color = ChartTextPrimary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 9.sp,
                                maxLines = 1
                            )
                            for (i in lines.indices) {
                                TooltipLineRow(lines[i].text, lines[i].color)
                            }
                        }
                    }
                }
            }
        }

        if (points.isNotEmpty()) {
            val xLabels = remember(points) { buildTimeAxisLabels(points) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 40.dp),
                horizontalArrangement = if (xLabels.size <= 1) Arrangement.Center else Arrangement.SpaceBetween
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

/**
 * Menjajarkan label sumbu Y tepat di tengah vertikal tiap garis grid horizontal.
 */
@Composable
private fun AlignedYAxisLabels(
    labels: List<String>,
    verticalPadDp: Float,
    modifier: Modifier = Modifier
) {
    Layout(
        content = {
            for (i in labels.indices) {
                Text(
                    text = labels[i],
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    maxLines = 1,
                    textAlign = TextAlign.End
                )
            }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val padPx = (verticalPadDp * density).roundToInt()
        val usableH = (constraints.maxHeight - padPx * 2).coerceAtLeast(1)
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val n = placeables.size
            if (n == 0) return@layout
            for (i in 0 until n) {
                val p = placeables[i]
                val ratio = if (n == 1) 0.5f else i.toFloat() / (n - 1).toFloat()
                val gy = padPx + (ratio * usableH).roundToInt()
                val py = (gy - p.height / 2).coerceIn(0, (constraints.maxHeight - p.height).coerceAtLeast(0))
                val px = (constraints.maxWidth - p.width).coerceAtLeast(0)
                p.placeRelative(x = px, y = py)
            }
        }
    }
}

@Composable
private fun ChartNonCoveringTooltipOverlay(
    anchorXFrac: Float,
    anchorYFrac: Float,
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
                val ax = (constraints.maxWidth * anchorXFrac.coerceIn(0f, 1f)).roundToInt()
                val ay = (constraints.maxHeight * anchorYFrac.coerceIn(0f, 1f)).roundToInt()
                val (tx, ty) = ServerChartMath.computeTooltipPlacement(
                    anchorX = ax,
                    anchorY = ay,
                    plotW = constraints.maxWidth,
                    plotH = constraints.maxHeight,
                    tipW = placeable.width,
                    tipH = placeable.height,
                    gapPx = (10f * density).roundToInt()
                )
                placeable.placeRelative(x = tx, y = ty)
            }
        }
    }
}

@Composable
private fun TooltipLineRow(text: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = text,
            color = ChartTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun MetricStatTile(
    dotColor: Color,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(RamTrackBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                color = ChartTextMuted,
                fontFamily = FontFamily.Monospace,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = value,
            color = ChartTextPrimary,
            fontFamily = RoxPixelDisplayFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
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
    val availableMb = (res.memTotalMb - res.memUsedMb).coerceAtLeast(0L)

    val usedWeight = usedMb.toFloat() / totalMb.toFloat()
    val remainingAfterUsed = (totalMb - usedMb).coerceAtLeast(0L)
    val cacheBarMb = cacheBufRawMb.coerceAtMost(remainingAfterUsed)
    val cacheWeight = cacheBarMb.toFloat() / totalMb.toFloat()
    val freeWeight = (1f - usedWeight - cacheWeight).coerceIn(0f, 1f)

    val maxProcRssMb = processes.maxOfOrNull { it.rssMb }?.coerceAtLeast(1f) ?: 1f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "TASK MANAGER · RAM",
                color = ChartTextPrimary,
                fontFamily = RoxPixelDisplayFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.width(6.dp))
            AgentRamCapBadge(
                agentPeakRamMb = res.agentPeakRamMb,
                showCapText = true
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(ChartBarTrack)
                    .border(1.dp, ChartCardBorder, RoundedCornerShape(5.dp))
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RamSegmentLegend(ChartViolet, "Pakai ${usedMb}M", Modifier.weight(1f))
                RamSegmentLegend(ChartCyan, "Cache ${cacheBufRawMb}M", Modifier.weight(1f))
                RamSegmentLegend(RamAvailableSlate, "Kosong ${availableMb}M", Modifier.weight(1f))
            }

            val swapText = if (res.swapTotalMb > 0L) {
                val swapPct = ((res.swapUsedMb.toFloat() / res.swapTotalMb.toFloat()) * 100f)
                    .coerceIn(0f, 100f)
                "Swap: ${res.swapUsedMb}/${res.swapTotalMb} MB (${formatDecimals(swapPct, 0)}%) · Total ${res.memTotalMb} MB"
            } else {
                "Swap: Off · Total ${res.memTotalMb} MB"
            }
            Text(
                text = swapText,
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "PID / PROSES",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 9.sp
                    )
                    Text(
                        text = "RSS · %",
                        color = ChartTextMuted,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 9.sp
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
        "Agen ${formatDecimals(safeRam, 1)}/28 MB"
    } else {
        "RAM Agen: ${formatDecimals(safeRam, 1)} MB (< 28 MB)"
    }

    Text(
        text = label,
        color = textColor,
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 3.dp)
    )
}

@Composable
private fun ServerQuickStatusBar(resources: ServerResourceMetrics) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ChartCardBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MetricStatTile(ChartViolet, "Uptime", formatCompactUptime(resources.uptimeSec), Modifier.weight(1f))
        MetricStatTile(ChartCyan, "tmux", "${resources.tmuxSessionCount} sesi", Modifier.weight(1f))
        MetricStatTile(AgentEmeraldBorder, "SSH", "${resources.sshClientCount} klien", Modifier.weight(1f))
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
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Text(
            text = label,
            color = ChartTextPrimary,
            fontFamily = FontFamily.Monospace,
            fontSize = 9.sp,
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

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(RamTrackBg)
            .border(1.dp, ChartCardBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.pid.toString(),
                    color = ChartTextMuted,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp
                )
                Text(
                    text = entry.name.ifBlank { "-" },
                    color = ChartTextPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "${formatDecimals(entry.rssMb, 1)}M · ${formatDecimals(entry.memPct, 1)}%",
                color = ChartViolet,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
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
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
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

private fun valueToY(
    value: Float,
    yMax: Float,
    verticalPad: Float,
    usableHeight: Float
): Float {
    val norm = (value / yMax.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
    return verticalPad + usableHeight * (1f - norm)
}

private fun buildTimeAxisLabels(points: List<ServerHistoryPoint>): List<String> {
    if (points.isEmpty()) return emptyList()
    if (points.size == 1) {
        return listOf(points[0].label.ifBlank { points[0].fullTime })
    }
    if (points.size <= 3) {
        return listOf(points.first().label, points.last().label)
    }
    return listOf(
        points.first().label,
        points[points.size / 2].label,
        points.last().label
    )
}

private fun computeNiceLoadCeiling(maxVal: Float): Float {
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

private fun computeNiceBytesCeiling(maxBps: Float): Float {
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

private fun formatDecimals(value: Float, decimals: Int): String {
    val safe = if (value.isFinite() && value > 0f) value else 0f
    return String.format(Locale.US, "%.${decimals}f", safe)
}

private fun formatCompactUptime(uptimeSec: Long): String {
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
