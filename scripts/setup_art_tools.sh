#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PIXELBOLT_DIR="${ROOT_DIR}/tools/pixelbolt"
PIXELBOLT_REPO="https://github.com/skulitom/Pixelbolt.git"
PIXELBOLT_COMMIT="4302855e9df881ce06848d02089e43448d5edb91"

if ! command -v node >/dev/null 2>&1; then
  echo "ERROR: node (>= 20) is required to run Pixelbolt CLI." >&2
  exit 1
fi

NODE_MAJOR="$(node -p "process.versions.node.split('.')[0]")"
if [[ "${NODE_MAJOR}" -lt 20 ]]; then
  echo "ERROR: Node.js >= 20 required, found $(node -v)." >&2
  exit 1
fi

if [[ ! -d "${PIXELBOLT_DIR}/.git" ]]; then
  mkdir -p "${ROOT_DIR}/tools"
  echo "Cloning Pixelbolt into ${PIXELBOLT_DIR}..."
  git clone --depth 1 "${PIXELBOLT_REPO}" "${PIXELBOLT_DIR}"
fi

echo "Pixelbolt ready: $(node "${PIXELBOLT_DIR}/bin/pixelbolt.js" --version 2>/dev/null || git -C "${PIXELBOLT_DIR}" rev-parse --short HEAD) (pinned baseline: ${PIXELBOLT_COMMIT:0:7})"

if python3 -c "import PIL" >/dev/null 2>&1; then
  echo "Python Pillow ready: $(python3 -c 'import PIL; print(PIL.__version__)')"
else
  echo "Installing Pillow from create-game-assets/scripts/requirements.txt..."
  python3 -m pip install -r "${ROOT_DIR}/.agents/skills/create-game-assets/scripts/requirements.txt"
fi
