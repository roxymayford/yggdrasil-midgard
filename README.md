<div align="center">

<img src="assets/yggdrasil_logo.png" alt="Yggdrasil & Midgard Logo" width="168" />

<h1>Yggdrasil &amp; Midgard</h1>

<p>
  <strong>Two developer worlds inside one Android app:</strong>
  a 2D pixel art SSH companion for persistent <code>tmux</code> sessions alongside a 100% offline Python scientific notebook.
</p>

<p>
  <a href="https://github.com/roxymayford/yggdrasil-midgard/releases/latest">
    <img src="https://img.shields.io/github/v/release/roxymayford/yggdrasil-midgard?style=for-the-badge&label=Release&color=2E7D32" alt="Latest Release" />
  </a>
  <a href="https://github.com/roxymayford/yggdrasil-midgard/actions/workflows/android-ci.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/roxymayford/yggdrasil-midgard/android-ci.yml?branch=main&style=for-the-badge&label=CI" alt="Android CI Status" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/License-MIT-F59E0B?style=for-the-badge&logo=opensourceinitiative&logoColor=white" alt="MIT License" />
  </a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-10%2B_(arm64)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 10+ arm64" />
  <img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.4.21" />
  <img src="https://img.shields.io/badge/Jetpack_Compose-Material_3-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Python-3.10_Offline-3776AB?style=flat-square&logo=python&logoColor=white" alt="Python 3.10 Offline" />
  <img src="https://img.shields.io/badge/Package_Version-v1.3.0-1F2937?style=flat-square" alt="Version 1.3.0" />
</p>

<p>
  <a href="#overview"><strong>Overview</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#architecture"><strong>Architecture</strong></a>
  &nbsp;&middot;&nbsp;
  <a href="#yggdrasil"><strong>Yggdrasil</strong></a>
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

## Two Realms, One Active Runtime

**Yggdrasil &amp; Midgard** opens at **Bifrost Gate**, an animated pixel art portal hub where you choose which realm to enter on launch (with an optional toggle to remember your last choice). Both realms share strict **single realm mutual exclusion** so mid range Android hardware never runs heavy SSH background services and a full CPython runtime at the same time.

<table>
  <thead>
    <tr>
      <th>Dimension</th>
      <th>Yggdrasil Realm</th>
      <th>Midgard Realm</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td><strong>Primary Role</strong></td>
      <td>Remote SSH client &amp; 2D pixel art <code>tmux</code> control room</td>
      <td>100% offline Python <code>3.10</code> Jupyter style notebook</td>
    </tr>
    <tr>
      <td><strong>Where Code Runs</strong></td>
      <td>Your remote Linux server inside persistent <code>tmux</code> sessions</td>
      <td>Locally on device inside isolated process <code>:midgard_kernel</code></td>
    </tr>
    <tr>
      <td><strong>Network Requirement</strong></td>
      <td>SSH over direct IP or Tailscale</td>
      <td>Zero internet required</td>
    </tr>
    <tr>
      <td><strong>Mutual Exclusion</strong></td>
      <td>Activating SSH automatically shuts down <code>:midgard_kernel</code></td>
      <td>Starting Midgard automatically disconnects active SSH tunnels</td>
    </tr>
  </tbody>
</table>

> **Thin Window Design for Remote Work:** Yggdrasil never keeps remote shell state solely inside the phone UI. Long running builds, watchers, and shells live inside persistent `tmux` sessions on your Linux host, staying alive even if you lock your screen, drop mobile signal, or swipe the Android app away.

<a id="architecture"></a>

## Architecture Overview

```mermaid
flowchart TD
    Gate["Bifrost Gate Launcher"] ==> Coord["RealmExclusivityCoordinator"]
    Coord ==>|Enter Remote Realm| Ygg["Yggdrasil Workspace"]
    Coord ==>|Enter Offline Realm| Mid["Midgard Workspace"]
    Ygg ==> Ssh["SSHJ Transport and tmux PTY"]
    Ygg ==>|Stops Runtime| StopK["Shutdown :midgard_kernel"]
    Mid ==> Kernel["Chaquopy :midgard_kernel"]
    Mid ==>|Drops Tunnels| StopS["Disconnect SSH Service"]
```

<a id="yggdrasil"></a>

## Yggdrasil: Remote SSH &amp; `tmux` Control Room

### Interactive 2D Pixel Art `tmux` World
* **Three Realms 60 FPS Platformer:** Explore Hell, Earth, and Heaven zones rendered from deterministic `32x32` tile maps and pixel art sprite sheets.
* **Arcade &amp; Direct Touch Controls:** Move with customizable multitouch controls (directional pad, `JUMP`, `ACT`, and left handed mode toggle) or tap portals and characters directly on canvas.
* **Live `tmux` Session Monitoring:** Each booth reflects a live `tmux` session on your host server, surfacing ANSI stripped pane output inside white comic speech bubbles, real time status shapes (`IDLE`, `WORKING`, `WAITING_APPROVAL`, `ERROR`, `OFFLINE`), quick command replies, and instant portal transitions into the attached shell.

### Full Termux Terminal (`tmux attach`)
* Integrates Termux `terminal-view` and `terminal-emulator` (`v0.118.3`) wired directly to an interactive SSH PTY channel.
* Ships with a customizable Extra Keys toolbar (`Esc`, `Ctrl`, `Alt`, `Tab`, arrows, common symbols), pinch to zoom typography, scrollback history, and clipboard copy and paste.

### World Tree &amp; Nine Realms Git Explorer
* **Nine Realms Overview:** Inspect Git repositories across your server alongside current branch, dirty file count, and ahead/behind indicators.
* **World Tree Visualization:** Render branches visually as an organic tree rooted at `main` with active branches extending upward.
* **Remote Git Actions:** Trigger `Fetch`, `Pull`, `Push`, and `Clone` operations safely over your existing authenticated SSH channel.

### Port Forwarding, File Transfers &amp; Security
* **Localhost SSH Tunnels &amp; In App Browser:** Forward multiple remote loopback services to Android and preview web interfaces without leaving the app.
* **SFTP Upload Queue &amp; Verified Outbox Export:** Share files directly from Android into organized remote `tmux` directories via `WorkManager`, and pull server exports back with `sha256sum` verification, archive safety guards, and optional host helpers in `scripts/server/`.
* **Task &amp; Reminder Organizer:** Maintain local Room checklists, scheduled reminders, and daily briefing notifications anchored to your `tmux` workflows.
* **Strong Cryptography &amp; Keepalive:** Supports Ed25519 and RSA keys stored in Android Keystore + Google Tink (`1.24.0`), Trust On First Use (TOFU) host key pinning, configurable 20 second keepalive heartbeats inside a persistent `specialUse` foreground service, optional WakeLock control, and seamless Tailscale support.

<a id="midgard"></a>

## Midgard: 100% Offline Python Notebook

Midgard bundles an on device CPython `3.10` environment powered by Chaquopy (`17.2.0`) so you can run data science scripts, explore CSV tables, train classical ML models, and inspect charts completely offline.

### Bundled Scientific Python Stack (`arm64-v8a`)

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

## Quick Start &amp; Installation

1. Ensure your device runs **Android 10+** (`minSdk 29`) with **`arm64-v8a`** CPU architecture.
2. Download the latest APK and checksum manifest from GitHub Releases:

<p align="left">
  <a href="https://github.com/roxymayford/yggdrasil-midgard/releases/latest">
    <img src="https://img.shields.io/badge/Download_APK-v1.3.0_(arm64)-16A34A?style=for-the-badge&logo=android&logoColor=white" alt="Download Yggdrasil & Midgard APK" />
  </a>
</p>

3. Verify the APK checksum locally (optional):

```bash
sha256sum -c SHA256SUMS.txt
```

4. Install directly via Android (enable "Install unknown apps" when prompted) or over USB/ADB:

```bash
adb install -r yggdrasil-midgard-v1.3.0-arm64-v8a.apk
```

<a id="build"></a>

## Building from Source

### Prerequisites
* **JDK 17** (Eclipse Temurin or OpenJDK 17)
* **Android SDK:** `compileSdk 37`, `platforms;android-37.0`, and `build-tools;37.0.0`
* **Python 3.10:** Required by Chaquopy `buildPython` during APK builds and for running Python tests

### Build &amp; Verification Commands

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

# 5. Build an unsigned release APK with R8 shrinking enabled
./gradlew assembleRelease
```

`assembleRelease` outputs `app/build/outputs/apk/release/app-release-unsigned.apk` because no private signing keystore is committed to this repository. Sign the release APK with your own keystore via `apksigner` before installing release builds on a device.

GitHub Actions (`.github/workflows/android-ci.yml`) runs every check automatically on push and pull request targeting `main`, including `sshd-integration` which spins up an ephemeral OpenSSH server to validate SFTP outbox transfers end to end.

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
      <td>Language &amp; UI</td>
      <td>Kotlin <code>2.4.21</code>, Jetpack Compose BOM <code>2026.09.00</code>, Material 3, Navigation Compose <code>2.10.2</code></td>
    </tr>
    <tr>
      <td>Build Tooling</td>
      <td>Android Gradle Plugin <code>9.5.1</code>, KSP <code>2.3.14</code>, Chaquopy <code>17.2.0</code></td>
    </tr>
    <tr>
      <td>Storage &amp; Jobs</td>
      <td>Room <code>2.8.5</code>, DataStore Preferences <code>1.3.0</code>, WorkManager <code>2.12.0</code>, Kotlinx Serialization <code>1.8.0</code></td>
    </tr>
    <tr>
      <td>SSH &amp; Security</td>
      <td>SSHJ <code>0.41.2</code>, BouncyCastle <code>1.87</code>, EdDSA <code>0.3.0</code>, Google Tink <code>1.24.0</code></td>
    </tr>
    <tr>
      <td>Terminal Engine</td>
      <td>Termux <code>terminal-view</code> &amp; <code>terminal-emulator</code> (<code>v0.118.3</code>)</td>
    </tr>
    <tr>
      <td>Test Tooling</td>
      <td>JUnit Jupiter <code>5.11.4</code>, Kotlinx Coroutines Test <code>1.11.0</code>, Turbine <code>1.2.0</code>, AndroidX Work Testing, Python <code>unittest</code></td>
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
      <td>CI workflow for Python checks, Kotlin lint, unit tests, APK builds, and OpenSSH integration suite</td>
    </tr>
    <tr>
      <td><code>app/build.gradle.kts</code></td>
      <td>Android SDK config, dependencies, R8 release settings, and Chaquopy Python <code>3.10</code> wheels</td>
    </tr>
    <tr>
      <td><code>app/src/main/kotlin/</code></td>
      <td>Bifrost Gate launcher, 2D world engine, SSH client, Git explorer, and Midgard notebook host</td>
    </tr>
    <tr>
      <td><code>app/src/main/python/</code></td>
      <td>Offline kernel loop, rich display hooks, dataset loader, and AST code assist engine</td>
    </tr>
    <tr>
      <td><code>app/src/main/assets/</code></td>
      <td>Runtime pixel art sprite sheets, tilesets, parallax backgrounds, sample CSV datasets, and server helper</td>
    </tr>
    <tr>
      <td><code>gradle/libs.versions.toml</code></td>
      <td>Centralized version catalog for plugins and dependencies</td>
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

This codebase originated under the early project name RoxTerm prior to evolving into the twin workspace suite of Yggdrasil and Midgard. To maintain upgrade compatibility with existing Android installs and server scripts, the application ID (`com.roxymayford.roxterm`) and helper filenames inside `scripts/server/` preserve that package and prefix convention.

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
    <img src="https://img.shields.io/badge/Sample_Datasets-BSD_3_Clause_%2F_CC0-6366F1?style=for-the-badge" alt="BSD-3-Clause / CC0" />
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
      <td>Sample Datasets (<code>iris.csv</code>, <code>tips.csv</code>, <code>penguins.csv</code>)</td>
      <td><code>BSD-3-Clause</code> / MIT / CC0 1.0 Public Domain (via <code>mwaskom/seaborn-data</code>)</td>
      <td><a href="app/src/main/assets/midgard/datasets/README.md"><code>datasets/README.md</code></a></td>
    </tr>
    <tr>
      <td>Termux Terminal Libraries (<code>terminal-view</code>, <code>terminal-emulator</code>)</td>
      <td>Upstream Termux Open Source Licenses (<code>v0.118.3</code>)</td>
      <td><a href="gradle/libs.versions.toml"><code>gradle/libs.versions.toml</code></a></td>
    </tr>
  </tbody>
</table>
