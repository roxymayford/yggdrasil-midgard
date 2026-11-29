package com.roxymayford.roxterm.data.tmux

import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.ProjectDirectory
import com.roxymayford.roxterm.domain.model.ProjectDirectoryResolver
import com.roxymayford.roxterm.domain.model.ProjectEnvironmentTag

/**
 * Pembangun perintah POSIX `sh` dan parser deterministik untuk mendeteksi folder proyek
 * (mis. repositori Git, Docker Compose, Node, Gradle, Go, Python) beserta path aktif `tmux` di server.
 */
object ProjectDirectoryParser {

    private const val MAX_DISCOVERED_DIRECTORIES = 60

    /**
     * Skrip POSIX `sh` non-rekursif (kedalaman maks 3) tanpa tanda kutip tunggal agar aman di-wrap
     * oleh [ShellQuoteEscaper.escapeSingleQuotes] dan berjalan di shell server apa pun (`dash`, `bash`, `zsh`).
     */
    val DISCOVER_PROJECTS_SHELL_SCRIPT: String = """
        _tab="$(printf "\t")"
        printf "HOME\t%s\n" "${'$'}HOME"
        tmux list-panes -a -F "TMUX${'$'}{_tab}#{pane_current_path}" 2>/dev/null || true
        rox_markers() {
          _d="${'$'}1"
          _m=""
          [ -e "${'$'}_d/.git" ] && _m="${'$'}{_m:+${'$'}_m,}git"
          for _f in docker-compose.prod.yml docker-compose.prod.yaml compose.prod.yml compose.prod.yaml; do
            if [ -f "${'$'}_d/${'$'}_f" ]; then _m="${'$'}{_m:+${'$'}_m,}docker,prod"; break; fi
          done
          case ",${'$'}_m," in *,docker,*) ;; *)
            for _f in docker-compose.yml docker-compose.yaml compose.yml compose.yaml; do
              if [ -f "${'$'}_d/${'$'}_f" ]; then _m="${'$'}{_m:+${'$'}_m,}docker"; break; fi
            done
            ;;
          esac
          [ -f "${'$'}_d/package.json" ] && _m="${'$'}{_m:+${'$'}_m,}node"
          if [ -f "${'$'}_d/build.gradle.kts" ] || [ -f "${'$'}_d/build.gradle" ] || [ -f "${'$'}_d/settings.gradle.kts" ] || [ -f "${'$'}_d/settings.gradle" ]; then
            _m="${'$'}{_m:+${'$'}_m,}gradle"
          fi
          [ -f "${'$'}_d/Cargo.toml" ] && _m="${'$'}{_m:+${'$'}_m,}rust"
          [ -f "${'$'}_d/go.mod" ] && _m="${'$'}{_m:+${'$'}_m,}go"
          if [ -f "${'$'}_d/pyproject.toml" ] || [ -f "${'$'}_d/requirements.txt" ]; then
            _m="${'$'}{_m:+${'$'}_m,}python"
          fi
          [ -f "${'$'}_d/pom.xml" ] && _m="${'$'}{_m:+${'$'}_m,}maven"
          [ -f "${'$'}_d/pubspec.yaml" ] && _m="${'$'}{_m:+${'$'}_m,}flutter"
          [ -f "${'$'}_d/Dockerfile" ] && _m="${'$'}{_m:+${'$'}_m,}dockerfile"
          [ -f "${'$'}_d/Makefile" ] && _m="${'$'}{_m:+${'$'}_m,}make"
          [ -f "${'$'}_d/artisan" ] && _m="${'$'}{_m:+${'$'}_m,}laravel"
          if [ -f "${'$'}_d/.env.production" ] || [ -f "${'$'}_d/.env.prod" ]; then
            _m="${'$'}{_m:+${'$'}_m,}env,prod"
          elif [ -f "${'$'}_d/.env" ]; then
            _m="${'$'}{_m:+${'$'}_m,}env"
          fi
          printf "%s" "${'$'}_m"
        }
        rox_skip_name() {
          case "${'$'}1" in
            .*|node_modules|vendor|dist|build|target|out|bin|lib|tmp|temp|cache|logs|log|snap|lost+found|__pycache__|venv|Pods|containerd|test-results|playwright-report|screenshots|backup|caddy|Sdk|sdk|miniconda3|anaconda3|anaconda|mambaforge|conda|Desktop|Documents|Downloads|Music|Pictures|Public|Templates|Videos)
              return 0 ;;
          esac
          return 1
        }
        rox_check_tree() {
          _base="${'$'}1"
          _allow_plain="${'$'}2"
          [ -d "${'$'}_base" ] && [ -r "${'$'}_base" ] && [ -x "${'$'}_base" ] || return 0
          for _p1 in "${'$'}_base"/*; do
            [ -d "${'$'}_p1" ] && [ -r "${'$'}_p1" ] && [ -x "${'$'}_p1" ] || continue
            rox_skip_name "${'$'}{_p1##*/}" && continue
            _t1="$(rox_markers "${'$'}_p1")"
            if [ -n "${'$'}_t1" ]; then
              printf "DIR\t%s\t%s\n" "${'$'}_p1" "${'$'}_t1"
              continue
            fi
            [ "${'$'}_allow_plain" -eq 1 ] && printf "DIR\t%s\tfolder\n" "${'$'}_p1"
            for _p2 in "${'$'}_p1"/*; do
              [ -d "${'$'}_p2" ] && [ ! -L "${'$'}_p2" ] && [ -r "${'$'}_p2" ] && [ -x "${'$'}_p2" ] || continue
              rox_skip_name "${'$'}{_p2##*/}" && continue
              _t2="$(rox_markers "${'$'}_p2")"
              if [ -n "${'$'}_t2" ]; then
                printf "DIR\t%s\t%s\n" "${'$'}_p2" "${'$'}_t2"
                continue
              fi
              for _p3 in "${'$'}_p2"/*; do
                [ -d "${'$'}_p3" ] && [ ! -L "${'$'}_p3" ] && [ -r "${'$'}_p3" ] && [ -x "${'$'}_p3" ] || continue
                rox_skip_name "${'$'}{_p3##*/}" && continue
                _t3="$(rox_markers "${'$'}_p3")"
                [ -n "${'$'}_t3" ] && printf "DIR\t%s\t%s\n" "${'$'}_p3" "${'$'}_t3"
              done
            done
          done
        }
        rox_check_tree "${'$'}HOME" 1
        for _root in /opt /srv /var/www /projects /workspace /app; do
          rox_check_tree "${'$'}_root" 0
        done
    """.trimIndent()

    /**
     * Membungkus skrip deteksi ke dalam `sh -c '...'` yang aman dieksekusi di atas saluran `exec` SSH.
     */
    fun buildDiscoveryCommand(): String =
        "sh -c ${ShellQuoteEscaper.escapeSingleQuotes(DISCOVER_PROJECTS_SHELL_SCRIPT)}"

    private data class RawDiscoveredRow(
        val path: String,
        val markers: List<String>
    )

    /**
     * Mem-parse output tab-separated dari perintah deteksi proyek menjadi daftar [ProjectDirectory]
     * yang tervalidasi, terklasifikasi (`PROD`, `LOCAL`, `HOME`, `ACTIVE`), dan terurut rapi.
     */
    fun parseDiscoveryOutput(rawOutput: String): List<ProjectDirectory> {
        var resolvedHome = ""
        val activeTmuxPaths = LinkedHashSet<String>()
        val rawDirs = LinkedHashMap<String, RawDiscoveredRow>()

        rawOutput.lineSequence().forEach { rawLine ->
            val line = rawLine.trimEnd('\r')
            if (line.isBlank()) return@forEach
            val parts = line.split('\t')
            when (parts.firstOrNull()?.trim()) {
                "HOME" -> {
                    val candidate = normalizeValidPath(parts.getOrNull(1))
                    if (candidate != null && candidate != "/") {
                        resolvedHome = candidate
                    }
                }
                "TMUX" -> {
                    val candidate = normalizeValidPath(parts.getOrNull(1))
                    if (candidate != null && candidate != "/") {
                        activeTmuxPaths.add(candidate)
                    }
                }
                "DIR" -> {
                    val candidate = normalizeValidPath(parts.getOrNull(1)) ?: return@forEach
                    if (candidate == "/") return@forEach
                    val markerCsv = parts.getOrNull(2).orEmpty()
                    val markers = markerCsv.split(',')
                        .asSequence()
                        .map { it.trim().lowercase() }
                        .filter { it.isNotEmpty() }
                        .distinct()
                        .toList()
                    val existing = rawDirs[candidate]
                    if (existing == null) {
                        rawDirs[candidate] = RawDiscoveredRow(candidate, markers)
                    } else {
                        rawDirs[candidate] = RawDiscoveredRow(
                            path = candidate,
                            markers = (existing.markers + markers).distinct()
                        )
                    }
                }
            }
        }

        val markerProjectPaths = rawDirs.values
            .filter { row -> row.markers.any { it != "folder" } }
            .map { it.path }

        val entriesByPath = LinkedHashMap<String, ProjectDirectory>()
        for (row in rawDirs.values) {
            val isPlainContainerOnly = row.markers == listOf("folder") &&
                markerProjectPaths.any { childPath -> childPath.startsWith("${row.path}/") }
            if (isPlainContainerOnly) continue

            entriesByPath[row.path] = ProjectDirectoryResolver.buildEntry(
                rawPath = row.path,
                homeDir = resolvedHome,
                rawMarkers = row.markers,
                isActiveTmuxWorkdir = row.path in activeTmuxPaths
            )
        }

        for (tmuxPath in activeTmuxPaths) {
            if (!entriesByPath.containsKey(tmuxPath)) {
                entriesByPath[tmuxPath] = ProjectDirectoryResolver.buildEntry(
                    rawPath = tmuxPath,
                    homeDir = resolvedHome,
                    rawMarkers = emptyList(),
                    isActiveTmuxWorkdir = true
                )
            }
        }

        val homePath = resolvedHome.ifEmpty { "~" }
        if (!entriesByPath.containsKey(homePath)) {
            entriesByPath[homePath] = ProjectDirectoryResolver.buildEntry(
                rawPath = homePath,
                homeDir = resolvedHome,
                rawMarkers = emptyList(),
                isActiveTmuxWorkdir = homePath in activeTmuxPaths
            )
        } else {
            val existingHome = entriesByPath[homePath]
            if (existingHome != null && existingHome.environmentTag != ProjectEnvironmentTag.HOME) {
                entriesByPath[homePath] = existingHome.copy(
                    displayName = ProjectDirectoryResolver.HOME_DISPLAY_NAME,
                    displayPath = "~",
                    environmentTag = ProjectEnvironmentTag.HOME
                )
            }
        }

        return ProjectDirectoryResolver
            .sortDirectories(entriesByPath.values.toList())
            .take(MAX_DISCOVERED_DIRECTORIES)
    }

    private fun normalizeValidPath(raw: String?): String? {
        val trimmed = raw?.trim()?.let { p -> if (p.length > 1) p.trimEnd('/') else p }.orEmpty()
        if (trimmed.isEmpty()) return null
        return try {
            ShellQuoteEscaper.validateWorkdir(trimmed)
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
