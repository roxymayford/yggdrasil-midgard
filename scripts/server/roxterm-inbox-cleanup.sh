#!/usr/bin/env bash
# ==============================================================================
# RoxTerm Unified Retention & Quota Cleanup (Tahap U5 + E6)
# 1. Inbox (~/roxterm-inbox): hapus berkas > 7 hari, .part yatim > 24 jam,
#    folder kosong, dan pangkas tertua jika melampaui kuota total 5 GB.
# 2. Outbox (~/roxterm-outbox): hapus berkas > 7 hari dan folder kosong.
# 3. Cache pratinjau/zip (~/.cache/roxterm-export): panggil roxterm-export.py prune
#    untuk menjaga ukuran <= 256 MB, thumbs/meta <= 24 jam, dan zip temp <= 2 jam.
# Seluruh penghapusan memakai realpath containment ketat tanpa mengikuti symlink.
# ==============================================================================

set -euo pipefail

INBOX_DIR="${ROXTERM_INBOX_DIR:-$HOME/roxterm-inbox}"
OUTBOX_DIR="${ROXTERM_OUTBOX_DIR:-$HOME/roxterm-outbox}"
CACHE_DIR="${ROXTERM_EXPORT_CACHE_DIR:-$HOME/.cache/roxterm-export}"
RETENTION_DAYS="${ROXTERM_INBOX_RETENTION_DAYS:-7}"
OUTBOX_RETENTION_DAYS="${ROXTERM_OUTBOX_RETENTION_DAYS:-$RETENTION_DAYS}"
PART_MAX_HOURS="${ROXTERM_INBOX_PART_HOURS:-24}"
MAX_INBOX_KB="${ROXTERM_INBOX_MAX_KB:-5242880}" # 5 GiB dalam KiB
EXPORT_SCRIPT="${ROXTERM_EXPORT_SCRIPT:-}"
SKIP_CACHE_PRUNE=0
DRY_RUN=0

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd -P)"

usage() {
    cat <<'EOF'
Pemakaian:
  roxterm-inbox-cleanup.sh [OPSI]

Opsi:
  --inbox-dir DIR             Lokasi root inbox (default: ~/roxterm-inbox)
  --outbox-dir DIR            Lokasi root outbox (default: ~/roxterm-outbox)
  --cache-dir DIR             Lokasi cache export (default: ~/.cache/roxterm-export)
  --retention-days N          Umur retensi inbox dalam hari (default: 7)
  --outbox-retention-days N   Umur retensi outbox dalam hari (default: 7)
  --part-hours N              Umur .part yatim inbox dalam jam (default: 24)
  --max-kb N | --max-gb N     Batas kuota total inbox (default: 5242880 KiB / 5 GiB)
  --export-script PATH        Path ke roxterm-export.py (opsional)
  --skip-cache-prune          Lewati pemanggilan roxterm-export.py prune
  --dry-run                   Simulasi tanpa menghapus berkas apa pun
EOF
}

require_non_negative_int() {
    local label="$1"
    local val="$2"
    if [[ ! "$val" =~ ^[0-9]+$ ]]; then
        echo "Nilai $label harus berupa bilangan bulat non-negatif: '$val'" >&2
        exit 2
    fi
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --inbox-dir)
            INBOX_DIR="${2:-}"
            shift 2
            ;;
        --outbox-dir)
            OUTBOX_DIR="${2:-}"
            shift 2
            ;;
        --cache-dir)
            CACHE_DIR="${2:-}"
            shift 2
            ;;
        --retention-days)
            RETENTION_DAYS="${2:-}"
            shift 2
            ;;
        --outbox-retention-days)
            OUTBOX_RETENTION_DAYS="${2:-}"
            shift 2
            ;;
        --part-hours)
            PART_MAX_HOURS="${2:-}"
            shift 2
            ;;
        --max-kb)
            MAX_INBOX_KB="${2:-}"
            shift 2
            ;;
        --max-gb)
            gb_val="${2:-}"
            require_non_negative_int "max-gb" "$gb_val"
            MAX_INBOX_KB=$((gb_val * 1024 * 1024))
            shift 2
            ;;
        --export-script)
            EXPORT_SCRIPT="${2:-}"
            shift 2
            ;;
        --skip-cache-prune)
            SKIP_CACHE_PRUNE=1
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

require_non_negative_int "retention-days" "$RETENTION_DAYS"
require_non_negative_int "outbox-retention-days" "$OUTBOX_RETENTION_DAYS"
require_non_negative_int "part-hours" "$PART_MAX_HOURS"
require_non_negative_int "max-kb" "$MAX_INBOX_KB"

HOME_REAL="$(realpath -- "$HOME")"

validate_safe_root() {
    local dir_path="$1"
    local label="$2"
    local sym_code="$3"
    local root_code="$4"

    if [[ -L "$dir_path" ]]; then
        echo "ROX_CLEANUP_ERR:${label}_SYMLINK_REJECTED" >&2
        exit "$sym_code"
    fi
    if [[ ! -d "$dir_path" ]]; then
        return 1
    fi
    local real_dir
    real_dir="$(realpath -- "$dir_path")"
    if [[ -z "$real_dir" || "$real_dir" == "/" || "$real_dir" == "$HOME_REAL" ]]; then
        echo "ROX_CLEANUP_ERR:UNSAFE_${label}_ROOT=$real_dir" >&2
        exit "$root_code"
    fi
    if (( DRY_RUN == 0 )); then
        chmod 700 "$real_dir" 2>/dev/null || true
    fi
    printf '%s' "$real_dir"
    return 0
}

is_strictly_inside_root() {
    local candidate="$1"
    local root_real="$2"
    local resolved
    resolved="$(realpath -m -- "$candidate")"
    [[ "$resolved" == "$root_real/"* ]]
}

delete_if_safe_under() {
    local target="$1"
    local root_real="$2"
    local label="$3"
    [[ -e "$target" || -L "$target" ]] || return 1
    if ! is_strictly_inside_root "$target" "$root_real"; then
        echo "ROX_CLEANUP_WARN:OUTSIDE_${label}=$target" >&2
        return 1
    fi
    if (( DRY_RUN == 1 )); then
        printf '[DRY-RUN] rm %s\n' "$target"
    else
        rm -f -- "$target"
    fi
    return 0
}

delete_payload_with_companions() {
    local target="$1"
    local root_real="$2"
    local parent_dir leaf base_no_ext
    parent_dir="$(dirname -- "$target")"
    leaf="$(basename -- "$target")"
    base_no_ext="${leaf%.*}"

    delete_if_safe_under "$target" "$root_real" "INBOX" || return 1
    delete_if_safe_under "$target.meta.json" "$root_real" "INBOX" || true
    if [[ -n "$base_no_ext" ]]; then
        delete_if_safe_under "$parent_dir/$base_no_ext.info.txt" "$root_real" "INBOX" || true
        while IFS= read -r -d '' frame_file; do
            delete_if_safe_under "$frame_file" "$root_real" "INBOX" || true
        done < <(find "$parent_dir" -maxdepth 1 ! -type l -type f -name "${base_no_ext}_frame_*.jpg" -print0 2>/dev/null || true)
    fi
    return 0
}

current_used_kb() {
    du -sk "$1" | awk '{print $1}'
}

# ==============================================================================
# Bagian 1: Inbox cleanup (retensi 7 hari, .part 24 jam, kuota 5 GB)
# ==============================================================================
deleted_part=0
deleted_expired=0
deleted_quota=0
inbox_used_kb=0
inbox_status="NO_INBOX"
INBOX_REAL=""

if INBOX_REAL="$(validate_safe_root "$INBOX_DIR" "INBOX" 41 42)"; then
    inbox_status="OK"
    part_minutes=$((PART_MAX_HOURS * 60))
    retention_minutes=$((RETENTION_DAYS * 1440))

    while IFS= read -r -d '' part_file; do
        base_file="${part_file%.part}"
        if delete_if_safe_under "$part_file" "$INBOX_REAL" "INBOX"; then
            deleted_part=$((deleted_part + 1))
            if [[ ! -f "$base_file" ]]; then
                delete_if_safe_under "$base_file.meta.json" "$INBOX_REAL" "INBOX" || true
            fi
        fi
    done < <(find "$INBOX_REAL" -mindepth 1 ! -type l -type f -name '*.part' -mmin +"$part_minutes" -print0 2>/dev/null || true)

    while IFS= read -r -d '' expired_file; do
        [[ -e "$expired_file" ]] || continue
        case "$expired_file" in
            *.meta.json|*.info.txt|*_frame_[0-9][0-9].jpg|*.part)
                if delete_if_safe_under "$expired_file" "$INBOX_REAL" "INBOX"; then
                    deleted_expired=$((deleted_expired + 1))
                fi
                ;;
            *)
                if delete_payload_with_companions "$expired_file" "$INBOX_REAL"; then
                    deleted_expired=$((deleted_expired + 1))
                fi
                ;;
        esac
    done < <(find "$INBOX_REAL" -mindepth 1 ! -type l -type f -mmin +"$retention_minutes" -print0 2>/dev/null || true)

    inbox_used_kb="$(current_used_kb "$INBOX_REAL")"
    if (( inbox_used_kb > MAX_INBOX_KB )); then
        mapfile -t oldest_candidates < <(
            find "$INBOX_REAL" -mindepth 1 ! -type l -type f \
                ! -name '*.part' ! -name '*.meta.json' ! -name '*.info.txt' ! -name '*_frame_[0-9][0-9].jpg' \
                -printf '%T@ %p\n' 2>/dev/null | sort -n | cut -d' ' -f2-
        )
        for candidate in "${oldest_candidates[@]}"; do
            (( inbox_used_kb <= MAX_INBOX_KB )) && break
            if [[ -f "$candidate" ]]; then
                if delete_payload_with_companions "$candidate" "$INBOX_REAL"; then
                    deleted_quota=$((deleted_quota + 1))
                fi
                if (( DRY_RUN == 0 )); then
                    inbox_used_kb="$(current_used_kb "$INBOX_REAL")"
                fi
            fi
        done

        if (( DRY_RUN == 0 && inbox_used_kb > MAX_INBOX_KB )); then
            mapfile -t fallback_candidates < <(
                find "$INBOX_REAL" -mindepth 1 ! -type l -type f -printf '%T@ %p\n' 2>/dev/null | sort -n | cut -d' ' -f2-
            )
            for candidate in "${fallback_candidates[@]}"; do
                (( inbox_used_kb <= MAX_INBOX_KB )) && break
                if [[ -f "$candidate" ]] && delete_if_safe_under "$candidate" "$INBOX_REAL" "INBOX"; then
                    deleted_quota=$((deleted_quota + 1))
                    inbox_used_kb="$(current_used_kb "$INBOX_REAL")"
                fi
            done
        fi
    fi

    if (( DRY_RUN == 0 )); then
        find "$INBOX_REAL" -mindepth 1 ! -type l -type d -empty -delete 2>/dev/null || true
        inbox_used_kb="$(current_used_kb "$INBOX_REAL")"
    fi
fi

# ==============================================================================
# Bagian 2: Outbox cleanup (retensi 7 hari & direktori kosong)
# ==============================================================================
outbox_deleted_expired=0
outbox_used_kb=0
outbox_status="NO_OUTBOX"
OUTBOX_REAL=""

if OUTBOX_REAL="$(validate_safe_root "$OUTBOX_DIR" "OUTBOX" 43 44)"; then
    outbox_status="OK"
    outbox_retention_minutes=$((OUTBOX_RETENTION_DAYS * 1440))

    while IFS= read -r -d '' expired_outbox; do
        [[ -e "$expired_outbox" ]] || continue
        if delete_if_safe_under "$expired_outbox" "$OUTBOX_REAL" "OUTBOX"; then
            outbox_deleted_expired=$((outbox_deleted_expired + 1))
        fi
    done < <(find "$OUTBOX_REAL" -mindepth 1 ! -type l -type f -mmin +"$outbox_retention_minutes" -print0 2>/dev/null || true)

    if (( DRY_RUN == 0 )); then
        find "$OUTBOX_REAL" -mindepth 1 ! -type l -type d -empty -delete 2>/dev/null || true
        outbox_used_kb="$(current_used_kb "$OUTBOX_REAL")"
    else
        outbox_used_kb="$(current_used_kb "$OUTBOX_REAL")"
    fi
fi

# ==============================================================================
# Bagian 3: Export cache cleanup (<= 256 MB, thumbs/meta <= 24j, temp zip <= 2j)
# ==============================================================================
cache_status="SKIPPED"
cache_pruned_count=0

resolve_export_script() {
    if [[ -n "$EXPORT_SCRIPT" && -f "$EXPORT_SCRIPT" ]]; then
        printf '%s' "$EXPORT_SCRIPT"
        return 0
    fi
    local installed="$HOME/.local/lib/roxterm/roxterm-export.py"
    if [[ -f "$installed" ]]; then
        printf '%s' "$installed"
        return 0
    fi
    local sibling="$SCRIPT_DIR/roxterm-export.py"
    if [[ -f "$sibling" ]]; then
        printf '%s' "$sibling"
        return 0
    fi
    return 1
}

if (( SKIP_CACHE_PRUNE == 0 )) && [[ ! -L "$CACHE_DIR" ]]; then
    if resolved_py="$(resolve_export_script)"; then
        if (( DRY_RUN == 1 )); then
            cache_status="DRY_RUN_READY"
            printf '[DRY-RUN] HOME=%s python3 %s prune (cache_dir=%s)\n' "$HOME" "$resolved_py" "$CACHE_DIR"
        else
            mkdir -p "$CACHE_DIR" && chmod 700 "$CACHE_DIR" 2>/dev/null || true
            if prune_json="$(python3 "$resolved_py" prune 2>/dev/null)"; then
                cache_status="OK"
                cache_pruned_count="$(python3 -c 'import json,sys; d=json.loads(sys.stdin.read()); print(int(d.get("deletedCount", 0)))' <<<"$prune_json" 2>/dev/null || echo 0)"
            else
                cache_status="WARN_PRUNE_FAILED"
            fi
        fi
    else
        cache_status="NO_SCRIPT"
    fi
elif [[ -L "$CACHE_DIR" ]]; then
    cache_status="CACHE_SYMLINK_SKIPPED"
fi

linger_state="unknown"
if command -v loginctl >/dev/null 2>&1; then
    linger_state="$(loginctl show-user "$(whoami)" -p Linger --value 2>/dev/null || echo unknown)"
fi

printf 'ROX_CLEANUP_INBOX_DIR=%s\n' "${INBOX_REAL:-$INBOX_DIR}"
printf 'ROX_CLEANUP_DELETED_PART=%d\n' "$deleted_part"
printf 'ROX_CLEANUP_DELETED_EXPIRED=%d\n' "$deleted_expired"
printf 'ROX_CLEANUP_DELETED_QUOTA=%d\n' "$deleted_quota"
printf 'ROX_CLEANUP_USED_KB=%s\n' "$inbox_used_kb"
printf 'ROX_CLEANUP_STATUS=%s\n' "$inbox_status"
printf 'ROX_CLEANUP_OUTBOX_DIR=%s\n' "${OUTBOX_REAL:-$OUTBOX_DIR}"
printf 'ROX_CLEANUP_OUTBOX_DELETED_EXPIRED=%d\n' "$outbox_deleted_expired"
printf 'ROX_CLEANUP_OUTBOX_USED_KB=%s\n' "$outbox_used_kb"
printf 'ROX_CLEANUP_OUTBOX_STATUS=%s\n' "$outbox_status"
printf 'ROX_CLEANUP_CACHE_STATUS=%s\n' "$cache_status"
printf 'ROX_CLEANUP_CACHE_PRUNED=%d\n' "$cache_pruned_count"
printf 'ROX_CLEANUP_LINGER=%s\n' "${linger_state:-unknown}"
