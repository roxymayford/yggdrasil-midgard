<div align="center">

<img src="assets/yggdrasil_logo.png" alt="Yggdrasil & Midgard Logo" width="168" />

<h1>Yggdrasil &amp; Midgard</h1>

<p>
  <strong>Multiplatform developer suite across Android and Windows Desktop:</strong>
  a 2D pixel art SSH control room for persistent <code>tmux</code> sessions alongside a 100% offline Python scientific notebook on Android.
</p>

<p>
  <a href="https://github.com/roxymayford/yggdrasil-midgard/releases/latest">
    <img src="https://img.shields.io/github/v/release/roxymayford/yggdrasil-midgard?style=for-the-badge&label=Release&color=2E7D32" alt="Latest Release" />
  </a>
  <a href="https://github.com/roxymayford/yggdrasil-midgard/actions/workflows/android-ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/roxymayford/yggdrasil-midgard/android-ci.yml?branch=main&style=for-the-badge&label=Android%20CI" alt="Android CI Status" />
  </a>
  <a href="https://github.com/roxymayford/yggdrasil-midgard/actions/workflows/desktop-windows.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/roxymayford/yggdrasil-midgard/desktop-windows.yml?branch=main&style=for-the-badge&label=Windows%20CI" alt="Windows Desktop CI Status" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge&logo=opensourceinitiative&logoColor=white" alt="MIT License" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B_(arm64)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+ arm64" />
  <img src="https://img.shields.io/badge/Windows-10%2B_(x64)-0078D6?style=flat-square&logo=windows&logoColor=white" alt="Windows 10+ x64" />
  <img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.4.21" />
  <img src="https://img.shields.io/badge/Rust-egui_%2B_russh-EA580C?style=flat-square&logo=rust&logoColor=white" alt="Rust Desktop" />
  <img src="https://img.shields.io/badge/Python-3.10_Offline-3776AB?style=flat-square&logo=python&logoColor=white" alt="Python 3.10 Offline" />
  <img src="https://img.shields.io/badge/Release_Version-v3.0.0-1F2937?style=flat-square" alt="Version 3.0.0" />
</p>

<p>
  <a href="#overview"><strong>Overview</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#architecture"><strong>Architecture</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#yggdrasil"><strong>Yggdrasil Android</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#desktop"><strong>Windows Desktop</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#midgard"><strong>Midgard</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#install"><strong>Install</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#build"><strong>Build</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#license"><strong>License</strong></a>
</p>

</div>

<a id="overview"></a>

## Two Realms Across Mobile and Desktop

**Yggdrasil &amp; Midgard** pairs a persistent remote SSH control room with an offline mobile Python workspace. On Android, launch begins at **Bifrost Gate**, where you choose either **Yggdrasil** or **Midgard** under strict single realm mutual exclusion so memory hungry runtimes never compete. On Windows PC, **Yggdrasil Desktop** delivers native 60 FPS desktop speed with split pane workflows, keyboard and mouse navigation, and direct clipboard screenshot uploads.

<table>
  <thead>
    <tr>
      <th>Platform &amp; Realm</th>
      <th>Primary Role</th>
      <th>Execution Runtime</th>
      <th>Network Requirement</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Yggdrasil (Android)</strong></td>
      <td>Remote SSH client &amp; 2D pixel art <code>tmux</code> control room</td>
      <td>Remote Linux host inside persistent <code>tmux</code> sessions</td>
      <td>SSH over direct IP or Tailscale</td>
    </tr>
    <tr>
      <td><strong>Yggdrasil Desktop (Windows x64)</strong></td>
      <td>Native desktop control room, split terminal, SFTP Inbox/Outbox, and Butler</td>
      <td>Remote Linux host over native async SSH (<code>russh</code>) + local SQLite</td>
      <td>SSH over direct IP or Tailscale</td>
    </tr>
    <tr>
      <td><strong>Midgard (Android)</strong></td>
      <td>100% offline Python <code>3.10</code> Jupyter style scientific notebook</td>
      <td>Locally on device inside isolated process <code>:midgard_kernel</code></td>
      <td>Zero internet required</td>
    </tr>
  </tbody>
</table>

> **Thin Window Design for Remote Work:** Neither mobile nor desktop keeps remote shell state solely inside the UI. Long running builds, watchers, and AI agent sessions live inside persistent `tmux` sessions on your Linux host, staying alive even if you close the app, lock your screen, or switch networks.

<a id="architecture"></a>

## Architecture Overview

```mermaid
flowchart TD
    Gate["Bifrost Gate Launcher (Android)"] ==> Coord["RealmExclusivityCoordinator"]
    Coord ==>|Enter Remote Realm| Ygg["Yggdrasil Android"]
    Coord ==>|Enter Offline Realm| Mid["Midgard Workspace"]
    Win["Yggdrasil Desktop (Windows x64)"] ==>|Native Async SSH| SshWin["russh + russh_sftp"]
    Ygg ==> Ssh["SSHJ Transport and tmux PTY"]
    Ygg ==>|Stops Runtime| StopK["Shutdown :midgard_kernel"]
    Mid ==> Kernel["Chaquopy :midgard_kernel"]
    Mid ==>|Drops Tunnels| StopS["Disconnect SSH Service"]
```

<a id="yggdrasil"></a>

## Yggdrasil: Android SSH &amp; `tmux` Control Room

### Interactive 2D Pixel Art `tmux` World
* **Equalized Three Realms &amp; Four Seasons:** Explore equalized `Hell`, `Earth`, and `Heaven` zones with dynamic Spring, Summer, Autumn, and Winter seasons, an orbiting Sun and Moon day/night cycle, snow physics, rain puddles, Giant Yggdrasil World Tree, Ratatoskr squirrel butler NPC, Erebus void vault keeper NPC, and a `2x2` Android home screen Ratatoskr pet widget.
* **Seven Deadly Sin Bots &amp; Modular Hero:** Command `tmux` booths skinned as all seven Sin Bots rendered in 2.5D perspective (`Sloth`, `Greed`, `Gluttony`, `Wrath`, `Envy`, `Lust`, `Pride`), and control a modular Devil hero sprite sheet with expressive reactions, rod walking animations, and 4 tier true to scale fish holding poses.
* **Earth Lake Fishing, SAGA &amp; MYTHIC Bosses:** Cast into the expanded 16 tile Earth Lake with realistic randomized wait delays (`5s` to `5m`), interactive tension minigame, and colossal SAGA &amp; MYTHIC bosses (`Aspidochelone`, `Umibozu`, `Hydra`, `Jörmungandr`, `Leviathan`, `Kraken`, `Moby Dick`, `Megalodon`) featuring full body dry land sprites, 16 frame cinematic bait intros, difficulty scaled boss battles (`>= 1m`), orchestral boss battle BGM with automatic roar ducking, and 7 cinematic boss SFX.
* **Mimir Shop, God Rod, God Bait &amp; 32 Frame Chibi Pets:** Open **Mimir Shop** through a pixel art ocean wave curtain to sell catches, unlock 8 tiered fishing rods up to the night glowing **God Rod** (`7x` Mythic/Saga rate, `14x` additive with **God Bait**, wide catch zone, `2x` gold, ice piercing), switch baits in inventory, store rods at the Nest Rack, and evolve any MYTHIC or SAGA catch into a roaming **32 frame Chibi Pet** through a Pokémon style evolution ritual.
* **Arcade &amp; Direct Touch Controls:** Move with customizable multitouch controls (directional pad, `JUMP`, `ACT`, and left handed mode toggle) or tap portals, shops, lake, and characters directly on canvas.
* **Live `tmux` Session Monitoring:** Each booth reflects a live `tmux` session on your host server, surfacing ANSI stripped pane output inside swipe to hide comic speech bubbles, real time status shapes (`IDLE`, `WORKING`, `WAITING_APPROVAL`, `ERROR`), quick command replies, and instant portal transitions into the attached shell.

### Full Termux Terminal (`tmux attach`)
* Integrates Termux `terminal-view` and `terminal-emulator` (`v0.118.3`) wired directly to an interactive SSH PTY channel.
* Ships with a customizable Extra Keys toolbar (`Esc`, `Ctrl`, `Alt`, `Tab`, arrows, common symbols), a swipe to hide Erebus peeking popup above the bar, pinch to zoom typography, scrollback history, and clipboard copy and paste.

### World Tree &amp; Nine Realms Git Explorer
* **Nine Realms Overview:** Inspect Git repositories across your server alongside current branch, dirty file count, and ahead or behind indicators.
* **World Tree Visualization:** Render branches visually as an organic tree rooted at `main` with active branches extending upward.
* **Remote Git Actions:** Trigger `Fetch`, `Pull`, `Push`, and `Clone` operations safely over your existing authenticated SSH channel.

### Port Forwarding, File Transfers &amp; Security
* **Localhost SSH Tunnels &amp; In App Browser:** Forward multiple remote loopback services to Android and preview web interfaces without leaving the app.
* **SFTP Upload Queue &amp; Verified Outbox Export:** Share files directly from Android into organized remote `tmux` directories via `WorkManager` using an auto refreshed agent dropdown selector, and pull server exports back with `sha256sum` verification, archive safety guards, and optional host helpers in `scripts/server/`.
* **Task &amp; Reminder Organizer:** Maintain local Room checklists, scheduled reminders, and daily briefing notifications anchored to your `tmux` workflows.
* **Strong Cryptography &amp; Keepalive:** Supports Ed25519 and RSA keys stored in Android Keystore + Google Tink (`1.24.0`), Trust On First Use (TOFU) host key pinning, configurable 20 second keepalive heartbeats inside a persistent `specialUse` foreground service, optional WakeLock control, and seamless Tailscale support.

<a id="desktop"></a>

## Yggdrasil Desktop (Windows x64)

Built natively in **Rust** (`eframe` / `egui` / `glow`) sharing the exact 2D sprite sheets, seven 2.5D Sin Bots, Equalized Three Realms map, living world cycle, and pixel visual styling of the Android client.

* **Native 60 FPS Game &amp; Split View Terminal:** Walk and jump with keyboard (`WASD` / arrows / `Space`) or click any booth directly on canvas to jump straight into its interactive `vt100` SSH PTY terminal, alongside an adjustable Split View pane, Extra Keys bar, and responsive HUD.
* **Crisp Modern Typography:** Renders UI menus, status pills, buttons, and terminal cells using **Plus Jakarta Sans** and **JetBrains Mono** with complete Unicode glyph fallbacks.
* **Instant `Ctrl+V` Screenshot Upload:** Capture any screenshot (`Win+Shift+S` or Copy Image) and press `Ctrl+V` anywhere inside the app (or click **Tempel SS** inside Inbox) to save it temporarily as PNG and queue it directly for SFTP upload to any `tmux` agent without triggering stray terminal paste bytes.
* **Friendly SSH &amp; Session Management Cards:** Auto connects on startup when credentials are ready, organizes server profiles inside collapsible cards with a native private key file picker, saves passphrases safely via Windows Credential Manager, enforces TOFU host key pinning, and displays active `tmux` sessions with matching character portraits.
* **Outbox Explorer &amp; Royal Butler Organizer:** Browse remote server outbox folders with safe bounded text and image previews plus SHA256 checks, and manage tasks backed by local SQLite (`rusqlite`) with bidirectional `~/roxterm-butler` server sync, priority badges, reminders, and XP progression.
* **Clean Desktop Integration:** Registers an explicit `Yggdrasil` identity for anti spam native Windows Toast notifications, system tray controls, automatic Desktop shortcut creation, and clean `Yggdrasil` naming inside Windows Task Manager.

<a id="midgard"></a>

## Midgard: 100% Offline Python Notebook (Android)

Midgard bundles an on device CPython `3.10` environment powered by Chaquopy (`17.2.0`) so you can run data science scripts, explore CSV tables, train classical ML models, and inspect charts completely offline.

### Bundled Scientific Python Stack (`arm64`)

<table>
  <thead>
    <tr>
      <th>Component</th>
      <th>Pinned Version</th>
      <th>Purpose</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td>Python Runtime</td>
      <td><code>3.10</code></td>
      <td>Embedded CPython interpreter via Chaquopy <code>17.2.0</code></td>
    </tr>
    <tr>
      <td><code>numpy</code></td>
      <td><code>1.23.3</code></td>
      <td>Dense arrays, vectorized operations, and linear algebra</td>
    </tr>
    <tr>
      <td><code>pandas</code></td>
      <td><code>2.1.3</code></td>
      <td>DataFrames, grouping, CSV parsing, and HTML table rendering</td>
    </tr>
    <tr>
      <td><code>scipy</code></td>
      <td><code>1.8.1</code></td>
      <td>Numerical optimization, distributions, and scientific routines</td>
    </tr>
    <tr>
      <td><code>scikit-learn</code></td>
      <td><code>1.3.2</code></td>
      <td>Preprocessing, regression, classification, clustering, and pipelines</td>
    </tr>
    <tr>
      <td><code>matplotlib</code></td>
      <td><code>3.6.0</code></td>
      <td>Publication style charts exported inline as crisp PNG outputs</td>
    </tr>
    <tr>
      <td><code>seaborn</code></td>
      <td><code>0.13.2</code></td>
      <td>Statistical plots with offline dataset loading patched to local assets</td>
    </tr>
  </tbody>
</table>

### Notebook Features &amp; Process Hardening
* **Jupyter `.ipynb` Compatible (`nbformat 4.5`):** Create, edit, run, clear, and reorder Code and Markdown cells with native Storage Access Framework (SAF) import and export.
* **Rich Inline Cell Outputs:** Displays `stdout`/`stderr` streams, interactive HTML DataFrame previews, inline PNG charts, and clean tracebacks with internal kernel frames stripped.
* **Bundled Offline Datasets:** Preloads `iris.csv`, `tips.csv`, and `penguins.csv` into local app storage so `midgard.load_dataset("iris")`, `seaborn.load_dataset("penguins")`, and `pandas.read_csv(...)` work without network access.
* **Offline Code Assist &amp; Parameter Guide:** Powered by `midgard_kernel/assist.py`, offering contextual completions for `from sklearn import ...`, alias attributes (`sns.`, `np.`, `pd.`), live callable signatures, and tappable `param=` keyword chips alongside a Python Extra Keys toolbar.
* **Isolated `:midgard_kernel` Process:** Executes Python inside a dedicated OS process backed by a `specialUse` foreground service with a live notification **Stop** action, automatic 10 minute idle shutdown, `MidgardMemoryGuard` memory pressure alerts, and OEM battery optimization guidance.

<a id="install"></a>

## Quick Start &amp; Installation (Android &amp; Windows)

Both the **Android APK** (`v3.0.0`) and **Windows Desktop EXE** releases are published on the **GitHub Releases** page.

<p align="left">
  <a href="https://github.com/roxymayford/yggdrasil-midgard/releases/latest">
    <img src="https://img.shields.io/badge/Download_Latest-Release_v3.0.0-16A34A?style=for-the-badge&logo=github&logoColor=white" alt="Download Yggdrasil & Midgard Releases" />
  </a>
</p>

### 1. Android (`v3.0.0`, Android 10+ `arm64`)
1. Download **`ygg_v3.0.0_release.apk`** from [GitHub Releases](https://github.com/roxymayford/yggdrasil-midgard/releases/latest).
2. Install directly on your Android phone (allow "Install unknown apps" when prompted) or via USB/ADB:

```bash
adb install -r ygg_v3.0.0_release.apk
```

### 2. Windows Desktop (Windows 10/11 `x64`)
1. Download **`yggdrasil_desktop_v2.0.0_windows_x64.exe`** from [GitHub Releases](https://github.com/roxymayford/yggdrasil-midgard/releases).
2. Double click the executable to launch directly (portable single binary; automatically creates your Desktop shortcut on first run).

<a id="build"></a>

## Building from Source

### Prerequisites
* **For Android:** JDK 17, Android SDK (`compileSdk 37`, `platforms;android-37.0`, `build-tools;37.0.0`), and Python `3.10`.
* **For Windows Desktop:** Stable Rust toolchain (Edition `2024`) with Cargo.

### Android Build &amp; Verification Commands

```bash
# 1. Clone the repository
git clone https://github.com/roxymayford/yggdrasil-midgard.git
cd yggdrasil-midgard

# 2. Run Midgard Python kernel & code assist tests
PYTHONPATH=app/src/main/python python3 -m unittest discover -s app/src/test/python -v

# 3. Verify server helper script parity & tests
cmp -s scripts/server/roxterm-export.py app/src/main/assets/server/roxterm-export.py
python3 -m unittest -v scripts/server/test_roxterm_export.py

# 4. Run Kotlin formatting, static checks, JVM unit tests, Android lint, and build debug APK
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug

# 5. Build a release APK with R8 shrinking enabled
./gradlew assembleRelease
```

### Windows Desktop Build &amp; Verification Commands

```bash
cd desktop
cargo test --locked
cargo clippy --locked --all-targets -- -D warnings
cargo build --release --locked
```

The release Windows binary is written to `desktop/target/release/yggdrasil-desktop.exe`.

GitHub Actions automatically runs Android verification (`.github/workflows/android-ci.yml`) and Windows executable compilation (`.github/workflows/desktop-windows.yml`) on every push targeting `main`.

<details>
<summary><strong>Technology Stack &amp; Repository Layout</strong></summary>

<br />

<table>
  <thead>
    <tr>
      <th>Layer</th>
      <th>Libraries &amp; Modules</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td>Android Language &amp; UI</td>
      <td>Kotlin <code>2.4.21</code>, Jetpack Compose BOM <code>2026.09.00</code>, Material 3, Navigation Compose <code>2.10.2</code></td>
    </tr>
    <tr>
      <td>Android Tooling &amp; Python</td>
      <td>Android Gradle Plugin <code>9.5.1</code>, KSP <code>2.3.14</code>, Chaquopy <code>17.2.0</code> (Python <code>3.10</code>)</td>
    </tr>
    <tr>
      <td>Android Storage &amp; SSH</td>
      <td>Room <code>2.8.5</code>, DataStore <code>1.3.0</code>, WorkManager <code>2.12.0</code>, SSHJ <code>0.41.2</code>, Tink <code>1.24.0</code></td>
    </tr>
    <tr>
      <td>Android Terminal Engine</td>
      <td>Termux <code>terminal-view</code> &amp; <code>terminal-emulator</code> (<code>v0.118.3</code>)</td>
    </tr>
    <tr>
      <td>Windows Desktop Stack</td>
      <td>Rust Edition <code>2024</code>, <code>eframe</code> <code>0.38.0</code> (<code>glow</code>), <code>russh</code> <code>0.66.1</code>, <code>russh-sftp</code> <code>4.0.0</code>, <code>vt100</code>, <code>rusqlite</code>, <code>arboard</code></td>
    </tr>
  </tbody>
</table>

<table>
  <thead>
    <tr>
      <th>Path</th>
      <th>Contents</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><code>.github/workflows/android-ci.yml</code></td>
      <td>Android CI for Python checks, Kotlin lint, unit tests, APK builds, and OpenSSH integration suite</td>
    </tr>
    <tr>
      <td><code>.github/workflows/desktop-windows.yml</code></td>
      <td>Windows x64 CI for Rust unit tests, Clippy strict checks, and release executable packaging</td>
    </tr>
    <tr>
      <td><code>app/</code></td>
      <td>Android application source, Chaquopy Python <code>3.10</code> kernel, pixel art assets, boss audio, and unit tests</td>
    </tr>
    <tr>
      <td><code>desktop/</code></td>
      <td>Windows Desktop Rust workspace, <code>build.rs</code> Windows resource metadata, fonts, and engine modules</td>
    </tr>
    <tr>
      <td><code>gradle/libs.versions.toml</code></td>
      <td>Centralized version catalog for Android plugins and dependencies</td>
    </tr>
    <tr>
      <td><code>scripts/server/</code></td>
      <td>Optional Linux host utilities for verified outbox export, cleanup timers, and push hooks</td>
    </tr>
    <tr>
      <td><code>licenses/PIXELIFY_SANS_OFL.txt</code></td>
      <td>SIL Open Font License 1.1 text for the bundled Pixelify Sans typeface</td>
    </tr>
  </tbody>
</table>

</details>

<details>
<summary><strong>Optional Remote Server Helpers (<code>scripts/server/</code>)</strong></summary>

<br />

* <code>scripts/server/roxterm-export.py</code>: Computes SHA256 checksums and generates bounded safe previews for SFTP outbox exports (kept in sync with <code>app/src/main/assets/server/roxterm-export.py</code>).
* <code>scripts/server/roxterm-inbox-cleanup.sh</code>, <code>.service</code>, and <code>.timer</code>: Periodic systemd timer managing 7 day inbox/outbox retention, 24 hour orphan <code>.part</code> removal, 5 GiB inbox quota enforcement, and bounded export preview cache pruning.
* <code>scripts/server/roxterm-tmux-notify.sh</code>: Lightweight <code>curl</code> notification script targeting <code>ntfy</code> when a monitored <code>tmux</code> pane changes state.

</details>

## Background Note on Naming

This codebase originated under the early project name RoxTerm prior to evolving into the twin workspace suite of Yggdrasil and Midgard. To maintain upgrade compatibility with existing Android installs and server scripts, the Android package ID (`com.roxymayford.roxterm`) and helper filenames inside `scripts/server/` preserve that prefix convention.

<a id="license"></a>

## License &amp; Attributions

<p>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Code_License-MIT_License-22C55E?style=for-the-badge&logo=opensourceinitiative&logoColor=white" alt="MIT License" />
  </a>
  <a href="licenses/PIXELIFY_SANS_OFL.txt">
    <img src="https://img.shields.io/badge/Font_License-SIL_OFL_1.1-3B82F6?style=for-the-badge" alt="SIL OFL 1.1" />
  </a>
  <a href="app/src/main/assets/midgard/datasets/README.md">
    <img src="https://img.shields.io/badge/Sample_Datasets-BSD_3_Clause_%2F_CC0-6366F1?style=for-the-badge" alt="BSD 3 Clause / CC0" />
  </a>
</p>

This project is open source software licensed under the **MIT License**. See [LICENSE](LICENSE) for complete legal text (`Copyright (c) 2026 RoxyMayford`).

<table>
  <thead>
    <tr>
      <th>&#9989; Permissions</th>
      <th>&#8505;&#65039; Conditions</th>
      <th>&#10060; Limitations</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td>
        &check; Commercial use<br />
        &check; Modification<br />
        &check; Distribution<br />
        &check; Private use
      </td>
      <td>
        &#8505;&#65039; Include license notice<br />
        &#8505;&#65039; Include copyright notice
      </td>
      <td>
        &cross; Liability<br />
        &cross; Warranty
      </td>
    </tr>
  </tbody>
</table>

### Third Party Notices

<table>
  <thead>
    <tr>
      <th>Component</th>
      <th>License</th>
      <th>Reference</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Pixelify Sans</strong> Font (<code>pixelify_sans.ttf</code>)</td>
      <td>SIL Open Font License 1.1</td>
      <td><a href="licenses/PIXELIFY_SANS_OFL.txt"><code>licenses/PIXELIFY_SANS_OFL.txt</code></a></td>
    </tr>
    <tr>
      <td><strong>Plus Jakarta Sans</strong> &amp; <strong>JetBrains Mono</strong> Desktop Fonts</td>
      <td>SIL Open Font License 1.1</td>
      <td><a href="desktop/assets/fonts/"><code>desktop/assets/fonts/</code></a></td>
    </tr>
    <tr>
      <td><strong>DejaVu Sans</strong> &amp; <strong>DejaVu Sans Mono</strong> Fallback Glyphs</td>
      <td>BitStream Vera / DejaVu Permissive License</td>
      <td><a href="desktop/assets/fonts/"><code>desktop/assets/fonts/</code></a></td>
    </tr>
    <tr>
      <td>Sample Datasets (<code>iris.csv</code>, <code>tips.csv</code>, <code>penguins.csv</code>)</td>
      <td>BSD 3 Clause / MIT / CC0 1.0 Public Domain (via <code>seaborn</code>)</td>
      <td><a href="app/src/main/assets/midgard/datasets/README.md"><code>datasets/README.md</code></a></td>
    </tr>
    <tr>
      <td>Termux Terminal Libraries (<code>terminal-view</code>, <code>terminal-emulator</code>)</td>
      <td>Upstream Termux Open Source Licenses (<code>v0.118.3</code>)</td>
      <td><a href="gradle/libs.versions.toml"><code>gradle/libs.versions.toml</code></a></td>
    </tr>
    <tr>
      <td>Desktop Rust Crates (<code>eframe</code>, <code>russh</code>, <code>vt100</code>, <code>rusqlite</code>, <code>arboard</code>)</td>
      <td>MIT / Apache 2.0</td>
      <td><a href="desktop/Cargo.toml"><code>desktop/Cargo.toml</code></a></td>
    </tr>
  </tbody>
</table>
