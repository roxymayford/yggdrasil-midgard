#!/usr/bin/env bash
# ==============================================================================
# RoxTerm Lightweight Server Notification Hook (Tahap 7 / T7.1)
# Mengirim push notification ringan lewat curl -> ntfy (Tailscale / private topic)
# ketika sesi agen tmux berhenti, menunggu konfirmasi, atau mengalami galat.
# Dirancang hemat memori untuk server 2 GB RAM (tanpa daemon tambahan yang boros).
# ==============================================================================

set -euo pipefail

CONFIG_FILE="${ROXTERM_NOTIFY_ENV:-$HOME/.config/roxterm/notify.env}"
if [[ -f "$CONFIG_FILE" ]]; then
    # shellcheck source=/dev/null
    source "$CONFIG_FILE"
fi

NTFY_URL="${ROXTERM_NTFY_URL:-}"
NTFY_TOPIC="${ROXTERM_NTFY_TOPIC:-}"
NTFY_TOKEN_FILE="${ROXTERM_NTFY_TOKEN_FILE:-}"
COOLDOWN_SECONDS="${ROXTERM_COOLDOWN_SECONDS:-120}"
STATE_DIR="${XDG_RUNTIME_DIR:-/tmp}/roxterm-notify-${UID:-$(id -u)}"
SESSION_REGEX='^[a-zA-Z0-9_.-]{1,64}$'

TARGET_SESSION=""
FORCED_EVENT=""
SCAN_ALL=0
DRY_RUN=0

usage() {
    cat <<'EOF'
Pemakaian:
  roxterm-tmux-notify.sh --session <nama_sesi> [--event <waiting|error|done|silence>] [--dry-run]
  roxterm-tmux-notify.sh --all [--dry-run]

Variabel lingkungan (atau ~/.config/roxterm/notify.env):
  ROXTERM_NTFY_URL          URL server ntfy, mis. http://100.64.0.10:8090
  ROXTERM_NTFY_TOPIC        Nama topik privat (hindari topik publik tanpa token)
  ROXTERM_NTFY_TOKEN_FILE   Opsional: path file berisi Bearer token (izin 600)
  ROXTERM_COOLDOWN_SECONDS  Jeda minimum antar-notifikasi per sesi+event (default: 120)
EOF
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --session)
            TARGET_SESSION="${2:-}"
            shift 2
            ;;
        --event)
            FORCED_EVENT="${2:-}"
            shift 2
            ;;
        --all)
            SCAN_ALL=1
            shift
            ;;
        --dry-run)
            DRY_RUN=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo "Argumen tidak dikenal: $1" >&2
            usage >&2
            exit 2
            ;;
    esac
done

validate_session_name() {
    local name="$1"
    if [[ ! "$name" =~ $SESSION_REGEX ]]; then
        echo "Nama sesi tmux tidak valid: '$name'" >&2
        return 1
    fi
}

classify_pane() {
    local pane_text="$1"
    local forced="$2"
    if [[ -n "$forced" ]]; then
        printf '%s' "$forced"
        return 0
    fi
    if printf '%s\n' "$pane_text" | grep -Eqi '(^|[^a-zA-Z])(traceback|panic:|fatal error|segmentation fault|command failed|permission denied|error:)'; then
        printf 'error'
        return 0
    fi
    if printf '%s\n' "$pane_text" | grep -Eqi '(\[y/n\]|\(y/n\)|approve\?|allow once|continue\?|press enter to|waiting for input|human approval)'; then
        printf 'waiting'
        return 0
    fi
    return 1
}

cooldown_allows() {
    local session="$1"
    local event_kind="$2"
    mkdir -p "$STATE_DIR"
    chmod 700 "$STATE_DIR" 2>/dev/null || true

    local stamp_file="$STATE_DIR/${session}_${event_kind}.stamp"
    local now_epoch
    now_epoch="$(date +%s)"
    if [[ -f "$stamp_file" ]]; then
        local last_epoch
        last_epoch="$(cat "$stamp_file" 2>/dev/null || echo 0)"
        if [[ "$last_epoch" =~ ^[0-9]+$ ]] && (( now_epoch - last_epoch < COOLDOWN_SECONDS )); then
            return 1
        fi
    fi
    printf '%s\n' "$now_epoch" > "$stamp_file"
    return 0
}

send_ntfy() {
    local session="$1"
    local event_kind="$2"
    local summary_line="$3"

    local priority="default"
    local title="RoxTerm [$session]"
    local tags="robot"
    case "$event_kind" in
        error)
            priority="high"
            title="RoxTerm ERROR [$session]"
            tags="warning"
            ;;
        waiting)
            priority="high"
            title="RoxTerm Menunggu Izin [$session]"
            tags="bell"
            ;;
        done|silence)
            priority="default"
            title="RoxTerm Selesai/Diam [$session]"
            tags="white_check_mark"
            ;;
    esac

    # Bersihkan karakter kontrol & pangkas ringkasan agar bebas kebocoran baris panjang
    local safe_summary
    safe_summary="$(printf '%s' "$summary_line" | tr -cd '[:print:] ' | cut -c1-140)"
    if [[ -z "$safe_summary" ]]; then
        safe_summary="Status agen berubah menjadi '$event_kind'."
    fi

    if (( DRY_RUN == 1 )); then
        printf '[DRY-RUN] topic=%s priority=%s title="%s" body="%s"\n' \
            "${NTFY_TOPIC:-unset}" "$priority" "$title" "$safe_summary"
        return 0
    fi

    if [[ -z "$NTFY_URL" || -z "$NTFY_TOPIC" ]]; then
        echo "ROXTERM_NTFY_URL atau ROXTERM_NTFY_TOPIC belum disetel; lewati pengiriman." >&2
        return 1
    fi

    local endpoint="${NTFY_URL%/}/$NTFY_TOPIC"
    local curl_args=(
        -fsS
        --max-time 5
        -H "Title: $title"
        -H "Priority: $priority"
        -H "Tags: $tags"
        -d "$safe_summary"
    )

    if [[ -n "$NTFY_TOKEN_FILE" && -f "$NTFY_TOKEN_FILE" ]]; then
        local bearer_token
        bearer_token="$(tr -d '[:space:]' < "$NTFY_TOKEN_FILE")"
        if [[ -n "$bearer_token" ]]; then
            curl_args+=(-H "Authorization: Bearer $bearer_token")
        fi
    fi

    curl "${curl_args[@]}" "$endpoint" >/dev/null
}

process_session() {
    local session="$1"
    local forced="$2"
    validate_session_name "$session"

    if ! tmux has-session -t "=$session" 2>/dev/null; then
        return 0
    fi

    local pane_snapshot
    pane_snapshot="$(tmux capture-pane -p -t "=$session" -S -20 2>/dev/null || true)"
    local detected_event
    if ! detected_event="$(classify_pane "$pane_snapshot" "$forced")"; then
        return 0
    fi

    if ! cooldown_allows "$session" "$detected_event"; then
        return 0
    fi

    local last_nonempty
    last_nonempty="$(printf '%s\n' "$pane_snapshot" | awk 'NF { line=$0 } END { print line }')"
    send_ntfy "$session" "$detected_event" "$last_nonempty"
}

if (( SCAN_ALL == 1 )); then
    mapfile -t sessions < <(tmux list-sessions -F '#{session_name}' 2>/dev/null || true)
    for sess in "${sessions[@]}"; do
        if [[ "$sess" =~ $SESSION_REGEX ]]; then
            process_session "$sess" "$FORCED_EVENT"
        fi
    done
elif [[ -n "$TARGET_SESSION" ]]; then
    process_session "$TARGET_SESSION" "$FORCED_EVENT"
else
    usage >&2
    exit 2
fi
