package com.roxymayford.roxterm.domain.model

import androidx.compose.runtime.Immutable

/**
 * Klasifikasi lingkungan untuk direktori kerja proyek yang terdeteksi di server SSH.
 */
@Immutable
enum class ProjectEnvironmentTag {
    PROD,
    LOCAL,
    HOME,
    ACTIVE,
    SERVER
}

/**
 * Representasi satu direktori proyek atau direktori kerja yang terdeteksi otomatis di server
 * beserta label ramah pengguna, lencana lingkungan, penanda stack teknologi, dan status sesi aktif.
 */
@Immutable
data class ProjectDirectory(
    val path: String,
    val displayPath: String,
    val displayName: String,
    val environmentTag: ProjectEnvironmentTag,
    val markers: List<String> = emptyList(),
    val isActiveTmuxWorkdir: Boolean = false
)

/**
 * Utilitas domain murni untuk menyusun label direktori proyek, menggabungkan daftar fallback saat
 * luring, mengurutkan prioritas tampilan, serta menyarankan nama sesi `tmux` yang aman dan unik.
 */
object ProjectDirectoryResolver {

    const val HOME_DISPLAY_NAME = "Home (~)"
    private const val MAX_SUGGESTED_SESSION_LENGTH = 48

    private val genericWrapperLeafNames = setOf(
        "deploy",
        "app",
        "prod",
        "production",
        "staging",
        "local",
        "dev",
        "src",
        "current",
        "release",
        "server"
    )

    private val moduleSubdirLeafNames = setOf(
        "web",
        "api",
        "backend",
        "frontend",
        "admin",
        "client"
    )

    private val containerParentNames = setOf(
        "home",
        "opt",
        "srv",
        "var",
        "www",
        "root",
        "projects",
        "project",
        "workspace",
        "workspaces",
        "code",
        "repos",
        "apps",
        "dev"
    )

    private val invalidSlugCharsRegex = Regex("""[^a-z0-9._-]+""")
    private val multiDashRegex = Regex("""-{2,}""")

    /**
     * Membangun [ProjectDirectory] terstruktur dari path absolut server, direktori `$HOME`,
     * penanda proyek mentah, dan status keaktifan `tmux`.
     */
    fun buildEntry(
        rawPath: String,
        homeDir: String,
        rawMarkers: List<String> = emptyList(),
        isActiveTmuxWorkdir: Boolean = false
    ): ProjectDirectory {
        val cleanHome = normalizePath(homeDir)
        val cleanPath = normalizePath(rawPath)
        val isHome = cleanPath == "~" || (cleanHome.isNotEmpty() && cleanPath == cleanHome)

        val cleanedMarkers = rawMarkers
            .asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != "prod" }
            .distinct()
            .toList()

        val hasProdMarker = rawMarkers.any { it.equals("prod", ignoreCase = true) }

        val displayPath = when {
            isHome -> "~"
            cleanHome.isNotEmpty() && cleanPath.startsWith("$cleanHome/") -> {
                "~/${cleanPath.removePrefix("$cleanHome/")}"
            }
            else -> cleanPath
        }

        val segments = cleanPath.split('/').filter { it.isNotEmpty() }
        val leaf = segments.lastOrNull() ?: cleanPath
        val parent = segments.getOrNull(segments.size - 2)
        val homeLeaf = cleanHome.trimEnd('/').substringAfterLast('/')

        val displayName = when {
            isHome -> HOME_DISPLAY_NAME
            parent != null &&
                (leaf.lowercase() in genericWrapperLeafNames || leaf.lowercase() in moduleSubdirLeafNames) &&
                parent.lowercase() !in containerParentNames &&
                parent != homeLeaf &&
                (cleanHome.isEmpty() || cleanPath != "$cleanHome/$leaf") -> {
                "$parent / $leaf"
            }
            else -> leaf
        }

        val isProdPath = cleanPath.startsWith("/opt/") ||
            cleanPath.startsWith("/srv/") ||
            cleanPath.startsWith("/var/www/") ||
            segments.any { seg ->
                val lower = seg.lowercase()
                lower == "prod" ||
                    lower == "production" ||
                    lower.endsWith("-prod") ||
                    lower.endsWith("_prod")
            }

        val environmentTag = when {
            isHome -> ProjectEnvironmentTag.HOME
            hasProdMarker || isProdPath -> ProjectEnvironmentTag.PROD
            cleanHome.isNotEmpty() && cleanPath.startsWith("$cleanHome/") -> ProjectEnvironmentTag.LOCAL
            isActiveTmuxWorkdir -> ProjectEnvironmentTag.ACTIVE
            else -> ProjectEnvironmentTag.SERVER
        }

        return ProjectDirectory(
            path = cleanPath,
            displayPath = displayPath,
            displayName = displayName,
            environmentTag = environmentTag,
            markers = cleanedMarkers,
            isActiveTmuxWorkdir = isActiveTmuxWorkdir
        )
    }

    /**
     * Mengurutkan direktori agar proyek dengan penanda terdeteksi muncul teratas,
     * diikuti sesi `tmux` aktif, folder biasa, dan `Home (~)` di bagian akhir.
     */
    fun sortDirectories(directories: List<ProjectDirectory>): List<ProjectDirectory> {
        if (directories.isEmpty()) return emptyList()
        return directories
            .distinctBy { it.path }
            .sortedWith(
                compareBy<ProjectDirectory>(
                    { tierRank(it) },
                    { it.displayName.lowercase() },
                    { environmentOrder(it.environmentTag) },
                    { it.path.lowercase() }
                )
            )
    }

    /**
     * Menggabungkan hasil deteksi server dengan direktori kerja yang diketahui dari roster lokal
     * serta memastikan opsi `Home (~)` selalu tersedia sebagai fallback aman.
     */
    fun mergeWithFallback(
        discovered: List<ProjectDirectory>,
        knownRosterWorkdirs: List<String> = emptyList()
    ): List<ProjectDirectory> {
        val byPath = LinkedHashMap<String, ProjectDirectory>()
        for (dir in discovered) {
            byPath[dir.path] = dir
        }

        val inferredHome = discovered.firstOrNull { it.environmentTag == ProjectEnvironmentTag.HOME }?.path.orEmpty()
        for (rawWorkdir in knownRosterWorkdirs) {
            val trimmed = normalizePath(rawWorkdir)
            if (trimmed.isEmpty() || trimmed == "~") continue
            if (trimmed == inferredHome) continue
            if (!byPath.containsKey(trimmed)) {
                byPath[trimmed] = buildEntry(
                    rawPath = trimmed,
                    homeDir = inferredHome,
                    rawMarkers = emptyList(),
                    isActiveTmuxWorkdir = false
                )
            }
        }

        val hasHome = byPath.values.any { it.environmentTag == ProjectEnvironmentTag.HOME }
        if (!hasHome) {
            byPath["~"] = buildEntry(
                rawPath = "~",
                homeDir = "",
                rawMarkers = emptyList(),
                isActiveTmuxWorkdir = false
            )
        }

        return sortDirectories(byPath.values.toList())
    }

    /**
     * Menghasilkan saran nama sesi `tmux` yang valid dan unik berdasarkan direktori proyek terpilih.
     * Mengembalikan string kosong jika pengguna memilih direktori `Home (~)` agar saran bilik bawaan tetap dipakai.
     */
    fun suggestSessionName(
        directory: ProjectDirectory,
        existingSessionNames: Collection<String>,
        allDirectories: List<ProjectDirectory> = emptyList()
    ): String {
        if (directory.environmentTag == ProjectEnvironmentTag.HOME || directory.path == "~") {
            return ""
        }

        val baseSlug = extractProjectSlug(directory)
        val hasSiblingWithSameBase = allDirectories.any { other ->
            other.path != directory.path &&
                other.environmentTag != ProjectEnvironmentTag.HOME &&
                extractProjectSlug(other) == baseSlug
        }

        val candidateBase = when {
            directory.environmentTag == ProjectEnvironmentTag.PROD &&
                !baseSlug.endsWith("prod") -> "$baseSlug-prod"
            directory.environmentTag == ProjectEnvironmentTag.LOCAL &&
                hasSiblingWithSameBase &&
                !baseSlug.endsWith("local") -> "$baseSlug-local"
            else -> baseSlug
        }.let { sanitizeSessionSlug(it) }

        val existingSet = existingSessionNames.map { it.trim() }.toHashSet()
        if (candidateBase !in existingSet) {
            return candidateBase
        }

        var suffix = 2
        while (suffix <= 999) {
            val suffixText = "-$suffix"
            val trimmedPrefix = candidateBase.take(MAX_SUGGESTED_SESSION_LENGTH - suffixText.length)
                .trimEnd('-', '.')
                .ifEmpty { "agent" }
            val candidate = "$trimmedPrefix$suffixText"
            if (candidate !in existingSet) {
                return candidate
            }
            suffix++
        }
        return candidateBase
    }

    private fun extractProjectSlug(directory: ProjectDirectory): String {
        val segments = directory.path.split('/').filter { it.isNotEmpty() }
        val leaf = segments.lastOrNull() ?: directory.displayName
        val parent = segments.getOrNull(segments.size - 2)
        val leafLower = leaf.lowercase()

        val rawSlug = when {
            parent != null &&
                leafLower in genericWrapperLeafNames &&
                parent.lowercase() !in containerParentNames -> parent
            parent != null &&
                leafLower in moduleSubdirLeafNames &&
                parent.lowercase() !in containerParentNames -> "$parent-$leaf"
            else -> leaf
        }
        return sanitizeSessionSlug(rawSlug)
    }

    private fun sanitizeSessionSlug(raw: String): String {
        val cleaned = invalidSlugCharsRegex
            .replace(raw.trim().lowercase(), "-")
            .let { multiDashRegex.replace(it, "-") }
            .trim('-', '.')
        return cleaned.take(MAX_SUGGESTED_SESSION_LENGTH).trimEnd('-', '.').ifEmpty { "agent" }
    }

    private fun normalizePath(rawPath: String): String {
        val trimmed = rawPath.trim()
        if (trimmed.isEmpty() || trimmed == "/") return trimmed
        return trimmed.trimEnd('/')
    }

    private fun tierRank(dir: ProjectDirectory): Int {
        if (dir.environmentTag == ProjectEnvironmentTag.HOME) return 3
        val hasProjectMarkers = dir.markers.any { it != "folder" }
        return when {
            hasProjectMarkers -> 0
            dir.isActiveTmuxWorkdir -> 1
            else -> 2
        }
    }

    private fun environmentOrder(tag: ProjectEnvironmentTag): Int = when (tag) {
        ProjectEnvironmentTag.PROD -> 0
        ProjectEnvironmentTag.LOCAL -> 1
        ProjectEnvironmentTag.ACTIVE -> 2
        ProjectEnvironmentTag.SERVER -> 3
        ProjectEnvironmentTag.HOME -> 4
    }
}
