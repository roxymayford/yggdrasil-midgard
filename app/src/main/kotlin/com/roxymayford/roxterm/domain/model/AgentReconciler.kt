package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.repository.TmuxRepository

/**
 * Hasil rekonsiliasi antara daftar roster agen tersimpan dan daftar sesi `tmux` aktif dari server.
 */
@Immutable
data class ReconciliationResult(
    val updatedRoster: List<AgentRosterEntry>,
    val reconciledSessions: List<AgentSession>,
    val missingSessions: List<AgentRosterEntry>,
    val newlyDiscoveredSessionNames: List<String>,
    val revivedSessionNames: List<String>
) {
    /**
     * Daftar sesi (termasuk sesi hilang berstatus [AgentStatus.OFFLINE]) yang diizinkan tampil di lantai ruangan 2D.
     */
    val visibleWorldSessions: List<AgentSession>
        get() {
            val visibleNames = updatedRoster
                .asSequence()
                .filter { it.isVisibleInRoom }
                .map { it.sessionName }
                .toHashSet()
            return reconciledSessions.filter { it.sessionName in visibleNames }
        }
}

/**
 * Merekonsiliasi daftar agen tersimpan lokal dengan sesi `tmux` yang hidup tanpa menghapus sesi hilang secara diam-diam.
 */
object AgentReconciler {

    const val MISSING_SESSION_COMMAND = "offline"
    const val MISSING_SESSION_SNIPPET = "[Sesi tidak aktif • Ketuk untuk menghidupkan ulang]"

    private val botSkinSlots = listOf(
        CharacterSkin.ENGINEER,
        CharacterSkin.CYBORG,
        CharacterSkin.COMMANDER,
        CharacterSkin.GLUTTONY,
        CharacterSkin.WRATH,
        CharacterSkin.ENVY,
        CharacterSkin.LUST,
        CharacterSkin.PRIDE
    )

    /**
     * Menggabungkan [persistedRoster] dengan [liveSessions]:
     * - Sesi yang sudah ada mempertahankan `assignedSkin`, `paletteVariant`, dan `isVisibleInRoom`,
     *   serta memulihkan `isSessionMissing = false` bila sebelumnya hilang.
     * - Sesi baru dari server otomatis ditambahkan ke roster dengan slot skin/varian yang tersedia.
     * - Sesi lama yang tidak ditemukan pada [liveSessions] tetap dipertahankan dan ditandai
     *   `isSessionMissing = true` + [AgentStatus.OFFLINE] agar pengguna bisa menghidupkannya ulang atau menghapusnya.
     */
    fun reconcile(
        persistedRoster: List<AgentRosterEntry>,
        liveSessions: List<AgentSession>,
        nowEpochSeconds: Long = currentEpochSeconds()
    ): ReconciliationResult {
        val safeNow = nowEpochSeconds.coerceAtLeast(0L)
        val deduplicatedPersisted = deduplicateRoster(persistedRoster)
        val liveByName = LinkedHashMap<String, AgentSession>(liveSessions.size)
        for (session in liveSessions) {
            if (session.sessionName.isNotBlank() && !liveByName.containsKey(session.sessionName)) {
                liveByName[session.sessionName] = session
            }
        }

        val updatedRoster = ArrayList<AgentRosterEntry>(deduplicatedPersisted.size + liveByName.size)
        val reconciledSessions = ArrayList<AgentSession>(deduplicatedPersisted.size + liveByName.size)
        val missingSessions = ArrayList<AgentRosterEntry>()
        val newlyDiscoveredNames = ArrayList<String>()
        val revivedNames = ArrayList<String>()
        val assignedPersistedNames = HashSet<String>(deduplicatedPersisted.size)
        val usedSkins = HashSet<CharacterSkin>(deduplicatedPersisted.size)

        for (entry in deduplicatedPersisted) {
            assignedPersistedNames.add(entry.sessionName)
            usedSkins.add(entry.assignedSkin)

            val live = liveByName[entry.sessionName]
            if (live != null) {
                if (entry.isSessionMissing) {
                    revivedNames.add(entry.sessionName)
                }
                val updatedLastSeen = maxOf(
                    entry.lastSeenEpochSeconds,
                    live.lastActivityEpochSeconds.coerceAtLeast(0L),
                    safeNow
                )
                val updatedWorkdir = live.currentPath.trim().takeIf { it.isNotEmpty() } ?: entry.workdir
                val updatedEntry = entry.copy(
                    isSessionMissing = false,
                    lastSeenEpochSeconds = updatedLastSeen,
                    workdir = updatedWorkdir
                )
                updatedRoster.add(updatedEntry)
                reconciledSessions.add(live.copy(assignedSkin = entry.assignedSkin))
            } else {
                val missingEntry = entry.copy(isSessionMissing = true)
                updatedRoster.add(missingEntry)
                missingSessions.add(missingEntry)
                reconciledSessions.add(buildMissingSession(missingEntry))
            }
        }

        var extraSlotIndex = 0
        for ((sessionName, live) in liveByName) {
            if (sessionName in assignedPersistedNames) continue

            val (skin, variant) = allocateSkinAndVariant(
                preferredSkin = live.assignedSkin,
                usedSkins = usedSkins,
                totalExistingCount = updatedRoster.size,
                extraSlotIndex = extraSlotIndex
            )
            if (updatedRoster.size >= 2) {
                extraSlotIndex += 1
            }
            usedSkins.add(skin)

            val seenAt = maxOf(live.lastActivityEpochSeconds.coerceAtLeast(0L), safeNow)
            val newEntry = AgentRosterEntry(
                sessionName = sessionName,
                assignedSkin = skin,
                paletteVariant = variant,
                isVisibleInRoom = true,
                isSessionMissing = false,
                lastSeenEpochSeconds = seenAt,
                workdir = live.currentPath.trim().ifEmpty { "~" }
            )
            updatedRoster.add(newEntry)
            newlyDiscoveredNames.add(sessionName)
            reconciledSessions.add(live.copy(assignedSkin = skin))
        }

        return ReconciliationResult(
            updatedRoster = updatedRoster,
            reconciledSessions = reconciledSessions,
            missingSessions = missingSessions,
            newlyDiscoveredSessionNames = newlyDiscoveredNames,
            revivedSessionNames = revivedNames
        )
    }

    /**
     * Menghidupkan ulang sesi `tmux` yang hilang di server lewat [tmuxRepository] dan memperbarui status roster.
     */
    suspend fun reviveMissingSession(
        sessionName: String,
        persistedRoster: List<AgentRosterEntry>,
        tmuxRepository: TmuxRepository,
        workdir: String = "~",
        nowEpochSeconds: Long = currentEpochSeconds()
    ): SshResult<List<AgentRosterEntry>> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }

        return when (val createResult = tmuxRepository.createAgentSession(validSession, workdir)) {
            is SshResult.Success -> {
                SshResult.Success(
                    markRevived(
                        persistedRoster = persistedRoster,
                        sessionName = validSession,
                        nowEpochSeconds = nowEpochSeconds,
                        workdir = workdir
                    )
                )
            }
            is SshResult.Failure -> createResult
        }
    }

    /**
     * Menandai satu entri sesi sebagai aktif kembali setelah sesi `tmux` dihidupkan ulang.
     */
    fun markRevived(
        persistedRoster: List<AgentRosterEntry>,
        sessionName: String,
        nowEpochSeconds: Long = currentEpochSeconds(),
        workdir: String? = null
    ): List<AgentRosterEntry> {
        val safeNow = nowEpochSeconds.coerceAtLeast(0L)
        val cleanWorkdir = workdir?.trim()?.ifEmpty { "~" }
        val deduplicated = deduplicateRoster(persistedRoster)
        val index = deduplicated.indexOfFirst { it.sessionName == sessionName }
        if (index < 0) {
            val (skin, variant) = allocateSkinAndVariant(
                preferredSkin = CharacterSkin.DEVIL,
                usedSkins = deduplicated.map { it.assignedSkin }.toSet(),
                totalExistingCount = deduplicated.size,
                extraSlotIndex = (deduplicated.size - 2).coerceAtLeast(0)
            )
            return deduplicated + AgentRosterEntry(
                sessionName = sessionName,
                assignedSkin = skin,
                paletteVariant = variant,
                isVisibleInRoom = true,
                isSessionMissing = false,
                lastSeenEpochSeconds = safeNow,
                workdir = cleanWorkdir ?: "~"
            )
        }

        return deduplicated.mapIndexed { idx, entry ->
            if (idx == index) {
                entry.copy(
                    isSessionMissing = false,
                    lastSeenEpochSeconds = maxOf(entry.lastSeenEpochSeconds, safeNow),
                    workdir = cleanWorkdir ?: entry.workdir
                )
            } else {
                entry
            }
        }
    }

    /**
     * Menghapus agen: jika terhubung dan sesi belum ditandai hilang, menghentikan sesi `tmux`
     * di server lewat [tmuxRepository] (atau menganggap sudah terhenti bila server melaporkan sesi
     * tidak ditemukan), lalu menghapus entri tersebut dari [persistedRoster].
     */
    suspend fun deleteAgentSession(
        sessionName: String,
        persistedRoster: List<AgentRosterEntry>,
        tmuxRepository: TmuxRepository,
        isConnected: Boolean,
        isSessionMissing: Boolean
    ): SshResult<List<AgentRosterEntry>> {
        val validSession = try {
            ShellQuoteEscaper.validateSessionName(sessionName)
        } catch (e: IllegalArgumentException) {
            return SshResult.Failure.CommandRejected(e.message ?: "Nama sesi tidak valid.")
        }

        if (isConnected && !isSessionMissing) {
            when (val killResult = tmuxRepository.killSession(validSession)) {
                is SshResult.Success -> Unit
                is SshResult.Failure.CommandRejected -> {
                    if (!isSessionAlreadyAbsentMessage(killResult.message)) {
                        return killResult
                    }
                }
                is SshResult.Failure -> return killResult
            }
        }

        return SshResult.Success(removeSession(persistedRoster, validSession))
    }

    /**
     * Menghapus entri sesi secara eksplisit atas permintaan pengguna (tidak pernah otomatis).
     */
    fun removeSession(
        persistedRoster: List<AgentRosterEntry>,
        sessionName: String
    ): List<AgentRosterEntry> {
        return deduplicateRoster(persistedRoster).filterNot { it.sessionName == sessionName }
    }

    private fun isSessionAlreadyAbsentMessage(message: String): Boolean {
        val lower = message.lowercase()
        return lower.contains("no server running") ||
            lower.contains("no sessions") ||
            lower.contains("failed to connect to server") ||
            lower.contains("no current target") ||
            lower.contains("can't find session") ||
            lower.contains("session not found")
    }

    /**
     * Memperbarui skin, varian palet, atau visibilitas ruangan untuk sesi tertentu pada roster.
     */
    fun updateEntryPreferences(
        persistedRoster: List<AgentRosterEntry>,
        sessionName: String,
        assignedSkin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null,
        isVisibleInRoom: Boolean? = null
    ): List<AgentRosterEntry> {
        return deduplicateRoster(persistedRoster).map { entry ->
            if (entry.sessionName == sessionName) {
                entry.copy(
                    assignedSkin = assignedSkin ?: entry.assignedSkin,
                    paletteVariant = paletteVariant ?: entry.paletteVariant,
                    isVisibleInRoom = isVisibleInRoom ?: entry.isVisibleInRoom
                )
            } else {
                entry
            }
        }
    }

    /**
     * Memperbarui preferensi entri roster atau menambahkannya bila sesi baru saja dibuat,
     * sehingga skin, varian palet, dan slot bilik pilihan tetap terjaga sebelum polling berikutnya.
     */
    fun upsertEntryPreferences(
        persistedRoster: List<AgentRosterEntry>,
        sessionName: String,
        assignedSkin: CharacterSkin? = null,
        paletteVariant: PaletteVariant? = null,
        isVisibleInRoom: Boolean? = null,
        preferredSlotIndex: Int? = null,
        workdir: String? = null,
        nowEpochSeconds: Long = currentEpochSeconds()
    ): List<AgentRosterEntry> {
        val safeNow = nowEpochSeconds.coerceAtLeast(0L)
        val cleanWorkdir = workdir?.trim()?.ifEmpty { "~" }
        val deduplicated = deduplicateRoster(persistedRoster)
        val existingIndex = deduplicated.indexOfFirst { it.sessionName == sessionName }
        if (existingIndex >= 0) {
            return deduplicated.mapIndexed { idx, entry ->
                if (idx == existingIndex) {
                    entry.copy(
                        assignedSkin = assignedSkin ?: entry.assignedSkin,
                        paletteVariant = paletteVariant ?: entry.paletteVariant,
                        isVisibleInRoom = isVisibleInRoom ?: entry.isVisibleInRoom,
                        isSessionMissing = false,
                        lastSeenEpochSeconds = maxOf(entry.lastSeenEpochSeconds, safeNow),
                        preferredSlotIndex = preferredSlotIndex ?: entry.preferredSlotIndex,
                        workdir = cleanWorkdir ?: entry.workdir
                    )
                } else {
                    entry
                }
            }
        }

        val usedSkins = deduplicated.map { it.assignedSkin }.toSet()
        val (fallbackSkin, fallbackVariant) = allocateSkinAndVariant(
            preferredSkin = assignedSkin ?: CharacterSkin.DEVIL,
            usedSkins = usedSkins,
            totalExistingCount = deduplicated.size,
            extraSlotIndex = (deduplicated.size - 2).coerceAtLeast(0)
        )
        return deduplicated + AgentRosterEntry(
            sessionName = sessionName,
            assignedSkin = assignedSkin ?: fallbackSkin,
            paletteVariant = paletteVariant ?: fallbackVariant,
            isVisibleInRoom = isVisibleInRoom ?: true,
            isSessionMissing = false,
            lastSeenEpochSeconds = safeNow,
            preferredSlotIndex = preferredSlotIndex,
            workdir = cleanWorkdir ?: "~"
        )
    }

    private fun buildMissingSession(entry: AgentRosterEntry): AgentSession {
        return AgentSession(
            sessionName = entry.sessionName,
            windowCount = 0,
            attachedClients = 0,
            lastActivityEpochSeconds = entry.lastSeenEpochSeconds,
            currentCommand = MISSING_SESSION_COMMAND,
            status = AgentStatus.OFFLINE,
            lastLineSnippet = MISSING_SESSION_SNIPPET,
            assignedSkin = entry.assignedSkin
        )
    }

    private fun allocateSkinAndVariant(
        preferredSkin: CharacterSkin,
        usedSkins: Set<CharacterSkin>,
        totalExistingCount: Int,
        extraSlotIndex: Int
    ): Pair<CharacterSkin, PaletteVariant> {
        val chosenSkin = if (preferredSkin != CharacterSkin.DEVIL && preferredSkin !in usedSkins) {
            preferredSkin
        } else {
            botSkinSlots.firstOrNull { it !in usedSkins }
                ?: botSkinSlots[totalExistingCount % botSkinSlots.size]
        }

        val chosenVariant = if (totalExistingCount < 2) {
            PaletteVariant.DEFAULT
        } else if (extraSlotIndex % 2 == 0) {
            PaletteVariant.CYBER_ENVY
        } else {
            PaletteVariant.CRIMSON_WRATH
        }

        return chosenSkin to chosenVariant
    }

    private fun deduplicateRoster(entries: List<AgentRosterEntry>): List<AgentRosterEntry> {
        if (entries.isEmpty()) return emptyList()
        val seen = HashSet<String>(entries.size)
        val result = ArrayList<AgentRosterEntry>(entries.size)
        for (entry in entries) {
            if (seen.add(entry.sessionName)) {
                result.add(entry)
            }
        }
        return result
    }

    private fun currentEpochSeconds(): Long = (System.currentTimeMillis() / 1_000L).coerceAtLeast(0L)
}
