package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bundel cadangan JSON v2 berisi daftar tugas, progres gamifikasi, dan pengaturan ringkasan harian Butler.
 */
@Immutable
@Serializable
data class ButlerBackupBundle(
    val schemaVersion: Int = ButlerBackupCodec.CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long = 0L,
    val items: List<ButlerTodoItem> = emptyList(),
    val stats: ButlerGamificationStats = ButlerGamificationStats(),
    val briefingSettings: ButlerDailyBriefingSettings = ButlerDailyBriefingSettings()
)

/**
 * Mode penggabungan saat mengimpor berkas cadangan JSON atau menyinkronkan dengan server SSH.
 */
enum class ButlerImportMode {
    MERGE,
    REPLACE
}

/**
 * Ringkasan hasil impor/gabung cadangan To-Do Butler.
 */
@Immutable
data class ButlerImportSummary(
    val addedCount: Int,
    val updatedCount: Int,
    val totalAfterCount: Int
)

/**
 * Codec JSON murni JVM untuk ekspor/impor cadangan v1 & v2, rekonsiliasi Last-Write-Wins (LWW),
 * dan pembuatan ringkasan Markdown `~/roxterm-butler/TODO.md` agar dapat dibaca agent di server.
 */
object ButlerBackupCodec {

    const val CURRENT_SCHEMA_VERSION = 2
    const val MAX_BACKUP_BYTES = 1_048_576
    const val MAX_IMPORT_ITEMS = 1_000

    private val prettyJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val compactJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val markdownDateFormatter = DateTimeFormatter.ofPattern(
        "yyyy-MM-dd HH:mm",
        Locale.forLanguageTag("id-ID")
    )

    /**
     * Mengubah [bundle] menjadi teks JSON berformat rapi untuk ekspor lokal maupun unggah ke server.
     */
    fun encode(bundle: ButlerBackupBundle): String {
        return prettyJson.encodeToString(
            ButlerBackupBundle.serializer(),
            bundle.copy(schemaVersion = CURRENT_SCHEMA_VERSION)
        )
    }

    /**
     * Mengurai teks JSON cadangan v2 ([ButlerBackupBundle]), amplop v1 (`items`), atau larik JSON mentah
     * menjadi [ButlerBackupBundle] yang tersanitasi aman.
     */
    fun decode(rawJson: String): ButlerBackupBundle {
        val trimmed = rawJson.trim()
        require(trimmed.isNotEmpty()) { "Berkas cadangan Butler kosong." }
        val byteSize = trimmed.toByteArray(Charsets.UTF_8).size
        require(byteSize <= MAX_BACKUP_BYTES) {
            "Ukuran berkas cadangan melebihi batas aman 1 MB."
        }

        val rootElement = try {
            compactJson.parseToJsonElement(trimmed)
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Format JSON cadangan Butler tidak valid: ${e.message}", e)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Format JSON cadangan Butler tidak valid: ${e.message}", e)
        }

        val parsed = try {
            when (rootElement) {
                is JsonArray -> {
                    val items = compactJson.decodeFromJsonElement(
                        ListSerializer(ButlerTodoItem.serializer()),
                        rootElement
                    )
                    ButlerBackupBundle(
                        schemaVersion = 1,
                        items = items
                    )
                }
                is JsonObject -> {
                    val obj = rootElement.jsonObject
                    require(obj.containsKey("items")) {
                        "JSON cadangan Butler wajib memiliki daftar 'items'."
                    }
                    compactJson.decodeFromJsonElement(ButlerBackupBundle.serializer(), obj)
                }
                else -> throw IllegalArgumentException("Struktur akar JSON cadangan Butler harus berupa objek atau array.")
            }
        } catch (e: SerializationException) {
            throw IllegalArgumentException("Gagal mengurai isi tugas cadangan Butler: ${e.message}", e)
        }

        val cleanItems = sanitizeImportedItems(parsed.items)
        val cleanStats = sanitizeStats(parsed.stats)
        val cleanSettings = parsed.briefingSettings.copy(
            hour = parsed.briefingSettings.hour.coerceIn(0, 23),
            minute = parsed.briefingSettings.minute.coerceIn(0, 59)
        )

        return ButlerBackupBundle(
            schemaVersion = parsed.schemaVersion,
            exportedAtEpochMs = parsed.exportedAtEpochMs.coerceAtLeast(0L),
            items = cleanItems,
            stats = cleanStats,
            briefingSettings = cleanSettings
        )
    }

    /**
     * Menggabungkan daftar lokal dan jarak jauh dengan aturan *Last-Write-Wins* per `id`.
     */
    fun mergeItems(
        local: List<ButlerTodoItem>,
        remote: List<ButlerTodoItem>
    ): Pair<List<ButlerTodoItem>, ButlerImportSummary> {
        val mergedById = LinkedHashMap<String, ButlerTodoItem>(local.size + remote.size)
        for (item in local) {
            mergedById[item.id] = item
        }

        var addedCount = 0
        var updatedCount = 0
        for (incoming in remote) {
            val existing = mergedById[incoming.id]
            if (existing == null) {
                mergedById[incoming.id] = incoming
                addedCount++
            } else if (effectiveTimestamp(incoming) > effectiveTimestamp(existing)) {
                mergedById[incoming.id] = incoming
                updatedCount++
            }
        }

        val resultList = mergedById.values.take(MAX_IMPORT_ITEMS)
        val summary = ButlerImportSummary(
            addedCount = addedCount,
            updatedCount = updatedCount,
            totalAfterCount = resultList.size
        )
        return resultList to summary
    }

    /**
     * Menggabungkan statistik gamifikasi secara monoton agar XP, Gems, dan streak terbaik tidak hilang.
     */
    fun mergeStats(
        local: ButlerGamificationStats,
        remote: ButlerGamificationStats
    ): ButlerGamificationStats {
        val localDate = local.lastCompletionDateIso
        val remoteDate = remote.lastCompletionDateIso
        val (fresherDate, fresherStreak) = when {
            remoteDate == null -> localDate to local.currentStreakDays
            localDate == null -> remoteDate to remote.currentStreakDays
            remoteDate > localDate -> remoteDate to remote.currentStreakDays
            localDate > remoteDate -> localDate to local.currentStreakDays
            else -> localDate to maxOf(local.currentStreakDays, remote.currentStreakDays)
        }
        return ButlerGamificationStats(
            totalXp = maxOf(local.totalXp, remote.totalXp),
            totalGems = maxOf(local.totalGems, remote.totalGems),
            currentStreakDays = fresherStreak,
            bestStreakDays = maxOf(local.bestStreakDays, remote.bestStreakDays),
            lastCompletionDateIso = fresherDate,
            totalCompletedEver = maxOf(local.totalCompletedEver, remote.totalCompletedEver),
            lastCelebrationEpochMs = maxOf(local.lastCelebrationEpochMs, remote.lastCelebrationEpochMs)
        )
    }

    /**
     * Merender daftar tugas dan statistik ke berkas Markdown `~/roxterm-butler/TODO.md`
     * agar AI agent di server SSH dapat langsung membaca prioritas dan antrean tugas user.
     */
    fun renderMarkdownSummary(
        items: List<ButlerTodoItem>,
        stats: ButlerGamificationStats,
        nowEpochMs: Long,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): String {
        val sorted = ButlerTodoLogic.sortTodos(items, nowEpochMs)
        val levelInfo = ButlerTodoLogic.computeLevelProgress(stats.totalXp)
        val timestampText = markdownDateFormatter.format(
            Instant.ofEpochMilli(nowEpochMs).atZone(zoneId)
        )

        val attentionItems = sorted.filter {
            !it.completed && (
                it.taskStatus == ButlerTaskStatus.WAITING_APPROVAL ||
                    it.taskStatus == ButlerTaskStatus.AWAITING_CONFIRM
                )
        }
        val overdueItems = sorted.filter {
            !it.completed &&
                ButlerTodoLogic.isOverdue(it, nowEpochMs) &&
                it !in attentionItems
        }
        val agentQueueItems = sorted.filter {
            !it.completed &&
                (it.taskStatus == ButlerTaskStatus.IN_PROGRESS || it.taskStatus == ButlerTaskStatus.QUEUED) &&
                it !in attentionItems &&
                it !in overdueItems
        }
        val activeItems = sorted.filter {
            !it.completed &&
                it !in attentionItems &&
                it !in overdueItems &&
                it !in agentQueueItems
        }
        val recentDoneItems = sorted.filter { it.completed }.take(20)

        return buildString {
            appendLine("# RoxTerm Royal Butler To-Do")
            appendLine()
            appendLine(
                "- Diperbarui: `$timestampText` | Level ${levelInfo.level} (${levelInfo.rankTitle}) " +
                    "| XP: ${stats.totalXp} | Gems: ${stats.totalGems} | Streak: ${stats.currentStreakDays}h"
            )
            appendLine()

            appendMarkdownSection("Butuh Perhatian Agent", attentionItems, nowEpochMs, zoneId)
            appendMarkdownSection("Terlambat", overdueItems, nowEpochMs, zoneId)
            appendMarkdownSection("Dikerjakan & Antrean Agent", agentQueueItems, nowEpochMs, zoneId)
            appendMarkdownSection("Tugas Aktif", activeItems, nowEpochMs, zoneId)
            appendMarkdownSection("Selesai Terbaru", recentDoneItems, nowEpochMs, zoneId)
        }
    }

    private fun StringBuilder.appendMarkdownSection(
        heading: String,
        sectionItems: List<ButlerTodoItem>,
        nowEpochMs: Long,
        zoneId: ZoneId
    ) {
        if (sectionItems.isEmpty()) return
        appendLine("## $heading")
        for (item in sectionItems) {
            val box = if (item.completed) "x" else " "
            val agentTag = item.linkedAgent?.let { " `@$it`" }.orEmpty()
            val statusTag = if (!item.completed && item.taskStatus != ButlerTaskStatus.TODO) {
                val queueSuffix = item.queuePosition?.let { " #$it" }.orEmpty()
                " `[${item.taskStatus.shortBadge}$queueSuffix]`"
            } else {
                ""
            }
            val dueTag = item.dueAtEpochMs?.let { due ->
                val formatted = markdownDateFormatter.format(Instant.ofEpochMilli(due).atZone(zoneId))
                val overdueSuffix = if (!item.completed && due <= nowEpochMs) " (TERLAMBAT)" else ""
                " (due `$formatted`$overdueSuffix)"
            }.orEmpty()
            appendLine("- [$box] **[${item.priority.shortBadge}]** ${item.title}$agentTag$statusTag$dueTag")
            if (item.notes.isNotBlank()) {
                val singleLineNotes = item.notes.replace('\n', ' ').replace('\r', ' ').trim()
                appendLine("  - Catatan: $singleLineNotes")
            }
        }
        appendLine()
    }

    private fun sanitizeImportedItems(rawItems: List<ButlerTodoItem>): List<ButlerTodoItem> {
        val seenIds = HashSet<String>(rawItems.size)
        val clean = ArrayList<ButlerTodoItem>(minOf(rawItems.size, MAX_IMPORT_ITEMS))
        for (item in rawItems) {
            val cleanId = item.id.trim()
            if (cleanId.isEmpty() || !seenIds.add(cleanId)) continue
            val cleanTitle = ButlerTodoLogic.sanitizeTitle(item.title)
            if (cleanTitle.isEmpty()) continue
            val cleanNotes = ButlerTodoLogic.sanitizeNotes(item.notes)
            val cleanAgent = ButlerTodoLogic.sanitizeLinkedAgent(item.linkedAgent)
            val normalizedStatus = if (item.completed) {
                ButlerTaskStatus.DONE
            } else {
                item.taskStatus
            }
            clean.add(
                item.copy(
                    id = cleanId,
                    title = cleanTitle,
                    notes = cleanNotes,
                    linkedAgent = cleanAgent,
                    taskStatus = normalizedStatus,
                    queuePosition = if (normalizedStatus == ButlerTaskStatus.QUEUED) {
                        item.queuePosition ?: 1
                    } else {
                        null
                    }
                )
            )
            if (clean.size >= MAX_IMPORT_ITEMS) break
        }
        return clean
    }

    private fun sanitizeStats(stats: ButlerGamificationStats): ButlerGamificationStats {
        val totalXp = stats.totalXp.coerceAtLeast(0)
        val totalGems = stats.totalGems.coerceAtLeast(0)
        val currentStreak = stats.currentStreakDays.coerceAtLeast(0)
        val bestStreak = maxOf(stats.bestStreakDays.coerceAtLeast(0), currentStreak)
        return stats.copy(
            totalXp = totalXp,
            totalGems = totalGems,
            currentStreakDays = currentStreak,
            bestStreakDays = bestStreak,
            totalCompletedEver = stats.totalCompletedEver.coerceAtLeast(0),
            lastCelebrationEpochMs = stats.lastCelebrationEpochMs.coerceAtLeast(0L)
        )
    }

    private fun effectiveTimestamp(item: ButlerTodoItem): Long {
        return maxOf(
            item.updatedAtEpochMs,
            item.completedAtEpochMs ?: 0L,
            item.dispatchedAtEpochMs ?: 0L,
            item.createdAtEpochMs
        )
    }
}
