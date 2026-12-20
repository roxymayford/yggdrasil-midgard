package com.roxymayford.roxterm.data.ssh

import com.roxymayford.roxterm.core.common.AppDispatchers
import com.roxymayford.roxterm.core.common.DefaultAppDispatchers
import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.domain.model.ListeningPort
import com.roxymayford.roxterm.domain.repository.SshRepository

/**
 * Parser deterministik bebas-Android untuk keluaran `ss -ltnpH` dan `netstat -ltnp`
 * guna menemukan port TCP lokal yang sedang aktif di server.
 */
object ListeningPortParser {

    val SYSTEM_PORTS = setOf(22, 25, 53, 67, 68, 111, 123, 631, 5353)

    val SYSTEM_PROCESSES = setOf(
        "sshd",
        "systemd-resolve",
        "systemd-resolved",
        "dnsmasq",
        "cupsd",
        "rpcbind",
        "chronyd",
        "ntpd"
    )

    private val ALLOWED_BIND_ADDRESSES = setOf(
        "127.0.0.1",
        "::1",
        "0.0.0.0",
        "*",
        "::",
        ""
    )

    private val WHITESPACE_REGEX = Regex("""\s+""")
    private val SS_PROCESS_REGEX = Regex("""users:\(\("([^"]+)"""")
    private val NETSTAT_PROCESS_REGEX = Regex("""^\d+/([^\s/:]+)$""")

    /**
     * Menguraikan baris mentah keluaran `ss` atau `netstat` menjadi daftar [ListeningPort] unik
     * yang diurutkan dengan port developer di atas dan port sistem di bagian bawah.
     */
    fun parse(rawOutput: String): List<ListeningPort> {
        if (rawOutput.isBlank()) {
            return emptyList()
        }

        val byPort = LinkedHashMap<Int, ListeningPort>()
        for (rawLine in rawOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val tokens = line.split(WHITESPACE_REGEX)
            if (tokens.size < 4) continue

            val localEndpoint = extractLocalEndpoint(tokens) ?: continue
            val colonIdx = localEndpoint.lastIndexOf(':')
            if (colonIdx < 0 || colonIdx == localEndpoint.lastIndex) continue

            val rawAddress = localEndpoint.substring(0, colonIdx)
            val port = localEndpoint.substring(colonIdx + 1).toIntOrNull() ?: continue
            if (port !in 1..65535) continue

            val normalizedAddr = rawAddress
                .substringBefore('%')
                .removePrefix("[")
                .removeSuffix("]")
            if (normalizedAddr !in ALLOWED_BIND_ADDRESSES) {
                continue
            }

            val displayAddr = when (normalizedAddr) {
                "127.0.0.1", "::1" -> normalizedAddr
                else -> "0.0.0.0"
            }

            val processName = extractProcessName(line, tokens)
            val isSystem = port in SYSTEM_PORTS ||
                (port < 1024 && processName != null && processName in SYSTEM_PROCESSES) ||
                processName == "sshd"

            val existing = byPort[port]
            if (existing == null) {
                byPort[port] = ListeningPort(
                    port = port,
                    bindAddress = displayAddr,
                    processName = processName,
                    isSystemPort = isSystem
                )
            } else {
                val mergedAddress = if (existing.bindAddress == "127.0.0.1" || displayAddr != "127.0.0.1") {
                    existing.bindAddress
                } else {
                    displayAddr
                }
                byPort[port] = existing.copy(
                    bindAddress = mergedAddress,
                    processName = existing.processName ?: processName,
                    isSystemPort = existing.isSystemPort && isSystem
                )
            }
        }

        return byPort.values.sortedWith(
            compareBy<ListeningPort> { it.isSystemPort }.thenBy { it.port }
        )
    }

    private fun extractLocalEndpoint(tokens: List<String>): String? {
        val first = tokens[0]
        return when {
            first.equals("LISTEN", ignoreCase = true) && tokens.size >= 5 -> tokens[3]
            first.startsWith("tcp", ignoreCase = true) &&
                tokens.size >= 6 &&
                tokens[5].equals("LISTEN", ignoreCase = true) -> tokens[3]
            else -> null
        }
    }

    private fun extractProcessName(line: String, tokens: List<String>): String? {
        val ssMatch = SS_PROCESS_REGEX.find(line)
        if (ssMatch != null) {
            return ssMatch.groupValues[1].trim().takeIf { it.isNotEmpty() && it != "-" }
        }
        for (i in 6 until tokens.size) {
            val match = NETSTAT_PROCESS_REGEX.find(tokens[i])
            if (match != null) {
                return match.groupValues[1].trim().takeIf { it.isNotEmpty() && it != "-" }
            }
        }
        return null
    }
}

/**
 * Pemindai port localhost/loopback di server via satu panggilan [SshRepository.execCommand].
 */
class ListeningPortScanner(
    private val sshRepository: SshRepository,
    private val dispatchers: AppDispatchers = DefaultAppDispatchers
) {

    /**
     * Memindai port TCP berstatus `LISTEN` di server remote.
     */
    suspend fun scan(): SshResult<List<ListeningPort>> {
        return when (val result = sshRepository.execCommand(SCAN_COMMAND, timeoutSeconds = SCAN_TIMEOUT_SECONDS)) {
            is SshResult.Success -> {
                val parsed = kotlinx.coroutines.withContext(dispatchers.default) {
                    ListeningPortParser.parse(result.data)
                }
                SafeLogger.d(TAG, "Scanned listening ports count=${parsed.size}")
                SshResult.Success(parsed)
            }
            is SshResult.Failure -> result
        }
    }

    companion object {
        private const val TAG = "ListeningPortScanner"
        const val SCAN_TIMEOUT_SECONDS = 5L
        const val SCAN_COMMAND =
            "ss -ltnpH 2>/dev/null || ss -ltnp 2>/dev/null || netstat -ltnp 2>/dev/null || ss -ltn 2>/dev/null"
    }
}
