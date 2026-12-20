package com.roxymayford.roxterm.data.upload

import com.roxymayford.roxterm.core.common.SafeLogger
import com.roxymayford.roxterm.core.common.SshResult
import com.roxymayford.roxterm.core.text.ShellQuoteEscaper
import com.roxymayford.roxterm.domain.model.UploadQuotaPolicy
import com.roxymayford.roxterm.domain.repository.SshRepository

enum class VideoExtractionStatus {
    EXTRACTED,
    SKIPPED_NO_FFMPEG,
    FAILED
}

/**
 * Hasil ekstraksi frame & metadata `ffprobe` di server untuk berkas video terunggah.
 */
data class VideoExtractionResult(
    val status: VideoExtractionStatus,
    val framePaths: List<String> = emptyList(),
    val infoFilePath: String? = null,
    val note: String? = null
) {
    val allChatArtifactPaths: List<String>
        get() = framePaths + listOfNotNull(infoFilePath)
}

/**
 * Menjalankan ekstraksi metadata & maksimal `6` frame JPEG berjarak merata untuk video di server
 * dengan pembatas ketat (`nice -n 19`, `ionice -c 3`, `-threads 1`, `MemoryMax=256M`, `timeout 30s`)
 * supaya tidak mengganggu RAM `1.9 GiB` atau sesi agent aktif.
 */
class VideoInboxExtractor(
    private val sshRepository: SshRepository
) {

    /**
     * Mengekstrak frame JPEG dan berkas `.info.txt` untuk video [finalFileName] di [targetDirRealPath].
     */
    suspend fun extractFramesAndMetadata(
        targetDirRealPath: String,
        finalFileName: String,
        originalName: String,
        sizeBytes: Long,
        sha256: String
    ): VideoExtractionResult {
        val validFinalName = ShellQuoteEscaper.validateSafeServerFileName(finalFileName)
        val cmd = buildRemoteExtractionCommand(
            targetDirRealPath = targetDirRealPath,
            finalFileName = validFinalName,
            originalName = originalName,
            sizeBytes = sizeBytes,
            sha256 = sha256
        )

        return when (val res = sshRepository.execCommand(cmd, timeoutSeconds = REMOTE_EXEC_TIMEOUT_SEC)) {
            is SshResult.Success -> parseExtractionOutput(res.data)
            is SshResult.Failure -> {
                SafeLogger.w(TAG, "Remote video extraction failed: ${res.message}")
                VideoExtractionResult(
                    status = VideoExtractionStatus.FAILED,
                    note = res.message
                )
            }
        }
    }

    companion object {
        private const val TAG = "VideoInboxExtractor"
        private const val REMOTE_EXEC_TIMEOUT_SEC = 45L
        private const val MEMORY_LIMIT = "256M"
        private const val CPU_QUOTA = "80%"
        private const val MAX_FRAMES = UploadQuotaPolicy.VIDEO_MAX_FRAMES

        /**
         * Membangun skrip shell POSIX terbatas untuk mengekstrak `info.txt` + maks 6 frame JPEG dari video.
         */
        fun buildRemoteExtractionCommand(
            targetDirRealPath: String,
            finalFileName: String,
            originalName: String,
            sizeBytes: Long,
            sha256: String
        ): String {
            val safeFinal = ShellQuoteEscaper.validateSafeServerFileName(finalFileName)
            val safeBase = safeFinal.substringBeforeLast('.')
            val cleanOriginal = ShellQuoteEscaper.sanitizeOriginalFileName(originalName)
            val escapedDir = ShellQuoteEscaper.escapeSingleQuotes(targetDirRealPath)
            val escapedFinal = ShellQuoteEscaper.escapeSingleQuotes(safeFinal)
            val escapedBase = ShellQuoteEscaper.escapeSingleQuotes(safeBase)
            val escapedOrig = ShellQuoteEscaper.escapeSingleQuotes(cleanOriginal)
            val escapedSha = ShellQuoteEscaper.escapeSingleQuotes(sha256)

            return """
                set -e
                INBOX_REAL=${'$'}(realpath -m -- "${'$'}HOME/roxterm-inbox")
                DIR_REAL=${'$'}(realpath -- $escapedDir)
                case "${'$'}DIR_REAL" in
                  "${'$'}INBOX_REAL"/*) ;;
                  *) echo "ROX_ERR:OUTSIDE_INBOX" >&2; exit 43 ;;
                esac
                FINAL_NAME=$escapedFinal
                BASE_NAME=$escapedBase
                FINAL_PATH="${'$'}DIR_REAL/${'$'}FINAL_NAME"
                [ -f "${'$'}FINAL_PATH" ] || { echo "ROX_ERR:NO_FILE" >&2; exit 44; }
                if ! command -v ffmpeg >/dev/null 2>&1 || ! command -v ffprobe >/dev/null 2>&1; then
                  echo "ROX_VIDEO_STATUS=NO_FFMPEG"
                  exit 0
                fi
                USE_SYSTEMD_RUN=0
                if command -v systemd-run >/dev/null 2>&1 && systemd-run --user --scope -p MemoryMax=$MEMORY_LIMIT -p CPUQuota=$CPU_QUOTA --quiet true 2>/dev/null; then
                  USE_SYSTEMD_RUN=1
                fi
                _rox_run() {
                  t_lim="${'$'}1"; shift
                  if [ "${'$'}USE_SYSTEMD_RUN" -eq 1 ]; then
                    systemd-run --user --scope -p MemoryMax=$MEMORY_LIMIT -p CPUQuota=$CPU_QUOTA --quiet nice -n 19 ionice -c 3 timeout "${'$'}t_lim" "${'$'}@"
                  else
                    (ulimit -v 524288 2>/dev/null || true; nice -n 19 ionice -c 3 timeout "${'$'}t_lim" "${'$'}@")
                  fi
                }
                PROBE_OUT=${'$'}(_rox_run 10s ffprobe -v error -show_entries format=duration,size,bit_rate -show_entries stream=index,codec_type,codec_name,width,height,r_frame_rate -of default=noprint_wrappers=1 "${'$'}FINAL_PATH" 2>/dev/null || true)
                DUR=${'$'}(printf "%s\n" "${'$'}PROBE_OUT" | awk -F= '/^duration=/{print ${'$'}2; exit}')
                FPS=${'$'}(awk -v d="${'$'}{DUR:-0}" 'BEGIN { d=d+0; if (d>2.0) { r=$MAX_FRAMES/d; if (r<0.05) r=0.05; if (r>2.0) r=2.0; printf "%.4f", r } else { printf "1" } }')
                rm -f "${'$'}DIR_REAL/${'$'}BASE_NAME"_frame_*.jpg 2>/dev/null || true
                _rox_run 30s ffmpeg -nostdin -hide_banner -loglevel error -threads 1 -i "${'$'}FINAL_PATH" -vf "fps=${'$'}FPS,scale='min(1280,iw)':-2" -frames:v $MAX_FRAMES -q:v 4 "${'$'}DIR_REAL/${'$'}BASE_NAME"_frame_%02d.jpg >/dev/null 2>&1 || true
                FRAME_LIST=""
                for f in "${'$'}DIR_REAL/${'$'}BASE_NAME"_frame_*.jpg; do
                  if [ -f "${'$'}f" ]; then
                    chmod 600 "${'$'}f"
                    F_REAL=${'$'}(realpath -- "${'$'}f")
                    echo "ROX_VIDEO_FRAME=${'$'}F_REAL"
                    FRAME_LIST="${'$'}FRAME_LIST${'$'}F_REAL\n"
                  fi
                done
                INFO_PATH="${'$'}DIR_REAL/${'$'}BASE_NAME.info.txt"
                {
                  printf "original_name=%s\n" $escapedOrig
                  printf "size_bytes=%s\n" "$sizeBytes"
                  printf "sha256=%s\n" $escapedSha
                  printf "video_path=%s\n" "${'$'}FINAL_PATH"
                  printf "%s\n" "${'$'}PROBE_OUT"
                  if [ -n "${'$'}FRAME_LIST" ]; then
                    printf "extracted_frames:\n%b" "${'$'}FRAME_LIST"
                  else
                    printf "extracted_frames: none\n"
                  fi
                } > "${'$'}INFO_PATH"
                chmod 600 "${'$'}INFO_PATH"
                INFO_REAL=${'$'}(realpath -- "${'$'}INFO_PATH")
                echo "ROX_VIDEO_INFO=${'$'}INFO_REAL"
                echo "ROX_VIDEO_STATUS=OK"
            """.trimIndent()
        }

        /**
         * Memparsing output `ROX_VIDEO_FRAME`, `ROX_VIDEO_INFO`, dan status serta memvalidasi ulang
         * setiap path melalui [ShellQuoteEscaper.validateSafeRemoteInboxPath].
         */
        fun parseExtractionOutput(rawOutput: String): VideoExtractionResult {
            var statusMarker = ""
            val frames = mutableListOf<String>()
            var infoPath: String? = null

            for (rawLine in rawOutput.lineSequence()) {
                val line = rawLine.trim()
                when {
                    line.startsWith("ROX_VIDEO_STATUS=") -> {
                        statusMarker = line.removePrefix("ROX_VIDEO_STATUS=").trim()
                    }
                    line.startsWith("ROX_VIDEO_FRAME=") -> {
                        val candidate = line.removePrefix("ROX_VIDEO_FRAME=").trim()
                        val validPath = runCatching {
                            ShellQuoteEscaper.validateSafeRemoteInboxPath(candidate)
                        }.getOrNull()
                        if (validPath != null && frames.size < MAX_FRAMES + 2) {
                            frames.add(validPath)
                        }
                    }
                    line.startsWith("ROX_VIDEO_INFO=") -> {
                        val candidate = line.removePrefix("ROX_VIDEO_INFO=").trim()
                        infoPath = runCatching {
                            ShellQuoteEscaper.validateSafeRemoteInboxPath(candidate)
                        }.getOrNull()
                    }
                }
            }

            if (statusMarker == "NO_FFMPEG") {
                return VideoExtractionResult(
                    status = VideoExtractionStatus.SKIPPED_NO_FFMPEG,
                    note = "ffmpeg belum tersedia di server; video asli tetap tersimpan."
                )
            }
            if (statusMarker == "OK" && (frames.isNotEmpty() || infoPath != null)) {
                return VideoExtractionResult(
                    status = VideoExtractionStatus.EXTRACTED,
                    framePaths = frames,
                    infoFilePath = infoPath
                )
            }
            return VideoExtractionResult(
                status = VideoExtractionStatus.FAILED,
                framePaths = frames,
                infoFilePath = infoPath,
                note = "Ekstraksi frame video gagal atau tidak menghasilkan frame."
            )
        }
    }
}
