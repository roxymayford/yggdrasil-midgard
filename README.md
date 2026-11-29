# Yggdrasil & Midgard

**Version:** `1.3.0` (`versionCode 6`) | **Platform:** Android 10+ (`minSdk 29`, `targetSdk 35`, `arm64-v8a`) | **License:** MIT

Yggdrasil & Midgard is an open source Android application built with Kotlin and Jetpack Compose that combines two dedicated developer workspaces behind a single entry portal, **Bifrost Gate**:

1. **Yggdrasil:** A remote SSH client and interactive 2D pixel art control hub for monitoring and operating persistent `tmux` sessions, browsing remote Git repositories, forwarding `localhost` ports, and transferring files over SFTP.
2. **Midgard:** A 100% offline Python `3.10` notebook environment inspired by Jupyter and Colab, executing scientific and machine learning workloads directly on your phone (`arm64-v8a`) in an isolated kernel process (`:midgard_kernel`).

## Core Architecture: Two Realms, One Active Runtime

Mobile hardware balances battery life, thermal limits, and RAM closely. To keep resource usage predictable on mid range phones, Yggdrasil and Midgard operate under **single realm mutual exclusion** coordinated by `RealmExclusivityCoordinator`:

* Entering **Yggdrasil** (or initiating an active SSH session) automatically stops the `:midgard_kernel` process and clears background Python execution.
* Entering **Midgard** (or binding `:midgard_kernel`) automatically disconnects active SSH tunnels and defers background SFTP worker scheduling.
* Returning to **Bifrost Gate** lets you switch cleanly between remote server work and local offline notebooks at any time, with an optional preference to remember your preferred workspace on launch.

For remote work, **Yggdrasil works strictly as a thin window**: your actual shells, compilers, long running scripts, and tools live inside persistent `tmux` sessions on your Linux host. Closing the Android app, locking the screen, or losing mobile connectivity never interrupts active `tmux` processes on the server.

## Yggdrasil: Remote SSH & `tmux` Session Workspace

### Interactive 2D Pixel Art `tmux` World

* **Three Realms 60 FPS Platformer:** Navigate an interactive 2D side view world (`Hell`, `Earth`, and `Heaven` zones) built on deterministic `32x32` tile maps and sprite sheets.
* **Multitouch & Direct Interaction:** Move using responsive arcade controls (`directional pad`, `JUMP`, `ACT`, with optional left handed layout) or tap portals and session avatars directly on canvas.
* **Live `tmux` Session Stations:** Each booth maps to a `tmux` session on your server, displaying ANSI stripped recent pane output inside a speech bubble, live state badges (`IDLE`, `WORKING`, `WAITING_APPROVAL`, `ERROR`, `OFFLINE`), quick command replies, and direct portal transitions into the interactive shell.

### Full Terminal Emulator (`tmux attach`)

* Powered by Termux `terminal-view` and `terminal-emulator` (`v0.118.3`) bridged directly to an SSH PTY channel.
* Includes an Extra Keys bar (`Esc`, `Ctrl`, `Alt`, `Tab`, arrow keys, and common shell symbols), pinch to zoom font sizing, full scrollback history, and clipboard copy and paste support.

### World Tree & Nine Realms Git Explorer

* Browse Git repositories hosted on your remote server in the **Nine Realms** overview, showing current branch, dirty status, and ahead/behind counts.
* Open **World Tree** to render an interactive visual branch tree with `main` as the trunk and feature branches extending outward.
* Trigger remote `Fetch`, `Pull`, `Push`, and `Clone` operations directly from the app over your authenticated SSH session.

### Localhost SSH Port Forwarding & In App Browser

* Create and manage multiple local SSH port forwards to remote `127.0.0.1` web servers, dashboards, or notebook instances.
* Preview forwarded services directly inside the built in web viewer without leaving the app.

### SFTP File Upload, Outbox Export & Butler Task Board

* **Upload Queue:** Share files from Android intents or pick files locally to upload over SFTP into organized remote `tmux` session directories, backed by `WorkManager` and notification progress updates.
* **Verified Server Export (`Outbox`):** Pull files generated on the server back to Android Downloads with `sha256sum` integrity checks, archive and image bomb validation, and optional server helper scripts in `scripts/server/`.
* **Task & Reminder Organizer:** Manage local Room database checklists, scheduled reminders, and daily summary notifications linked to specific `tmux` sessions.

### Connection Security & Keepalive

* **Encrypted Key Storage:** Supports Ed25519 and RSA SSH keys secured with Android Keystore and Google Tink (`1.24.0`).
* **Trust On First Use (TOFU):** Pins and verifies remote SSH host key fingerprints and warns immediately if a server key changes.
* **Persistent Background Service:** Runs a `specialUse` foreground service with configurable 20 second keepalive heartbeats, automatic reconnection, optional wake lock toggle, and compatibility with both direct SSH and Tailscale virtual networks.

## Midgard: 100% Offline Python Notebook

Midgard embeds a complete CPython `3.10` runtime on device via Chaquopy (`17.2.0`), requiring zero internet connection or remote server to execute code, analyze CSV data, train classical ML models, and plot graphs.

### Bundled Offline Scientific Stack (`arm64-v8a`)

| Package | Pinned Version | Role |
|---|---|---|
| Python Runtime | `3.10` | Embedded interpreter via Chaquopy `17.2.0` |
| `numpy` | `1.23.3` | Numerical arrays and linear algebra |
| `pandas` | `2.1.3` | DataFrames, aggregation, and CSV inspection |
| `scipy` | `1.8.1` | Scientific computing and statistics |
| `scikit-learn` | `1.3.2` | Preprocessing, regression, classification, and clustering |
| `matplotlib` | `3.6.0` | Chart rendering saved cleanly as inline PNG images |
| `seaborn` | `0.13.2` | Statistical visualization (patched to resolve bundled offline datasets) |

Bundled sample datasets (`iris.csv`, `tips.csv`, `penguins.csv`) under `app/src/main/assets/midgard/datasets/` are copied into app local storage so `midgard.load_dataset("name")`, `seaborn.load_dataset("name")`, and `pandas.read_csv(...)` work out of the box offline.

### Isolated Kernel Process (`:midgard_kernel`) & Memory Hardening

* Runs Python execution in a dedicated Android process (`android:process=":midgard_kernel"`) so memory pressure or heavy computations never disrupt the main UI process or leak SSH connections.
* Uses a `specialUse` foreground service with a live notification **Stop** button so long running cells continue when the screen turns off, alongside an automatic 10 minute idle shutdown timer.
* Includes `MidgardMemoryGuard` and `onTrimMemory` checks to warn before out of memory conditions and offers battery optimization whitelist guidance for aggressive OEM background limits.

### Jupyter `.ipynb` Compatibility & Offline Code Assist

* **Standard Format (`nbformat 4.5`):** Create, edit, run, clear, and reorder Code and Markdown cells with standard `.ipynb` persistence and Android Storage Access Framework (SAF) import and export.
* **Rich Inline Outputs:** Renders stdout/stderr streams, HTML DataFrame previews, base64 PNG Matplotlib/Seaborn plots, and formatted Python tracebacks.
* **Offline Code Assist & Parameter Guide:** Static AST/introspection assistance in `midgard_kernel/assist.py` provides contextual autocompletion for imports (`from sklearn import ...`), alias and module attributes (`sns.`, `np.`, `pd.`), live callable signatures, and tappable `param=` keyword chips while typing in any cell.
* **Python Extra Keys Bar:** Quick toolbar symbols (`Tab`, `()`, `[]`, `=`, `:`, `.`, quotes, `#`) tailored for editing Python comfortably on touch keyboards.

## Technology Stack

* **Language & UI:** Kotlin `2.4.21`, Jetpack Compose (BOM `2026.09.00`), Material 3, Navigation Compose `2.10.2`
* **Build System:** Android Gradle Plugin `9.5.1`, KSP `2.3.14`, Chaquopy `17.2.0`
* **Persistence & Background Work:** Room `2.8.5`, DataStore Preferences `1.3.0`, WorkManager `2.12.0`, Kotlinx Serialization `1.8.0`
* **Networking & Crypto:** SSHJ `0.41.2`, BouncyCastle `1.87`, EdDSA `0.3.0`, Google Tink `1.24.0`
* **Terminal Emulation:** Termux `terminal-view` & `terminal-emulator` (`v0.118.3`)
* **Testing:** JUnit Jupiter `5.11.4`, Kotlinx Coroutines Test `1.11.0`, Turbine `1.2.0`, AndroidX Work Testing, Python `unittest`

## Repository Structure

```text
.
├── .github/workflows/
│   └── android-ci.yml        # Automated CI: Python tests, lint, static checks, builds, OpenSSH suite
├── app/
│   ├── build.gradle.kts      # Android configuration, dependencies, Chaquopy Python 3.10 + wheels
│   └── src/
│       ├── main/
│       │   ├── assets/       # Runtime sprite sheets, tilesets, backgrounds, sample CSVs, server helper
│       │   ├── kotlin/       # Android UI, 2D world engine, SSH client, Git explorer, Midgard host
│       │   ├── python/       # Midgard kernel runner, rich display hooks, offline dataset loader, assist
│       │   └── res/          # Fonts, raw chiptune SFX WAVs, XML configs, themes
│       └── test/
│           ├── kotlin/       # JVM unit & SSH integration tests
│           └── python/       # Kernel & code assist unit tests
├── gradle/
│   ├── libs.versions.toml    # Pinned dependency and plugin version catalog
│   └── wrapper/              # Gradle wrapper metadata and JAR
├── licenses/
│   └── PIXELIFY_SANS_OFL.txt # SIL Open Font License 1.1 for the bundled Pixelify Sans font
├── scripts/server/           # Optional Linux host helpers for SFTP export, cleanup, and notifications
├── build.gradle.kts          # Root plugin configuration plus ktlintCheck and detekt tasks
├── LICENSE                   # MIT License
└── settings.gradle.kts       # Repository repositories (Google, Maven Central, JitPack for Termux)
```

## Building from Source

### Prerequisites

* **JDK 17** (Temurin or OpenJDK 17)
* **Android SDK:** `compileSdk 37`, `platforms;android-37.0`, and `build-tools;37.0.0`
* **Python 3.10:** Required by Chaquopy `buildPython` during Android compilation and for Python unit tests

### Local Commands

1. Clone the repository:

```bash
git clone https://github.com/roxymayford/yggdrasil-midgard.git
cd yggdrasil-midgard
```

2. Run Midgard Python unit tests:

```bash
PYTHONPATH=app/src/main/python python3 -m unittest discover -s app/src/test/python -v
```

3. Run optional server helper sync check and unit tests:

```bash
cmp -s scripts/server/roxterm-export.py app/src/main/assets/server/roxterm-export.py
python3 -m unittest -v scripts/server/test_roxterm_export.py
```

4. Run formatting, static checks, JVM unit tests, Android lint, and build the debug APK:

```bash
./gradlew ktlintCheck detekt testDebugUnitTest lintDebug assembleDebug
```

5. Build an unsigned release APK with R8 code shrinking enabled:

```bash
./gradlew assembleRelease
```

Note that `assembleRelease` produces `app/build/outputs/apk/release/app-release-unsigned.apk` by default because no private signing keystore is bundled in this repository. Sign the release APK with your own keystore using `apksigner` (or configure your own `signingConfigs` locally without committing keystore credentials) before installing release builds on a device.

### Automated CI Pipeline

Every push to `main` (and pull request targeting `main`) triggers `.github/workflows/android-ci.yml`, which executes:

1. `verify`: Server export script parity and Python unit tests, Midgard Python kernel unit tests, `ktlintCheck`, `detekt`, `testDebugUnitTest`, `lintDebug`, `assembleDebug`, and `assembleRelease`.
2. `sshd-integration`: Spins up an ephemeral local OpenSSH server inside the runner to verify SFTP file transfers, symlink containment, zip safety limits, and remote `sha256sum` validation via `OutboxSshdIntegrationTest`.

## Installing on Android

To sideload a locally built debug APK onto an Android 10+ device with `arm64-v8a` CPU architecture:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Alternatively, download the compiled APK from the GitHub Actions workflow artifacts or GitHub Releases page and open it directly on your Android device (enable "Install unknown apps" when prompted).

## Optional Remote Server Helpers (`scripts/server/`)

The `scripts/server/` directory provides lightweight utilities you can deploy optionally on your Linux SSH server (tested with low memory budgets):

* `roxterm-export.py`: Validates outbox files, computes SHA256 checksums, and safely generates bounded previews for remote downloads. An identical copy is bundled in `app/src/main/assets/server/roxterm-export.py`.
* `roxterm-inbox-cleanup.sh`, `roxterm-inbox-cleanup.service`, and `roxterm-inbox-cleanup.timer`: Periodic systemd cleanup timer handling 7 day inbox/outbox retention, 24 hour orphan `.part` removal, 5 GiB inbox quota trimming, and export preview cache pruning.
* `roxterm-tmux-notify.sh`: Lightweight `curl` notification hook for `ntfy` when a tracked `tmux` pane finishes work, hits an error, or waits for interactive confirmation.

## Background Note on Naming

This project originated under the working name RoxTerm before expanding into the twin workspace architecture of Yggdrasil and Midgard. For compatibility with existing installs and server setups, the Android application ID (`com.roxymayford.roxterm`), notification service classes, and helper filenames in `scripts/server/` preserve that package and prefix naming.

## License & Third Party Notices

* **Source Code:** Licensed under the **MIT License**. See [LICENSE](LICENSE) for full terms.
* **Pixelify Sans Font:** Bundled at `app/src/main/res/font/pixelify_sans.ttf` under the **SIL Open Font License 1.1**. See [licenses/PIXELIFY_SANS_OFL.txt](licenses/PIXELIFY_SANS_OFL.txt).
* **Bundled CSV Datasets (`app/src/main/assets/midgard/datasets/`):** Derived from `mwaskom/seaborn-data` (BSD-3-Clause), including `iris.csv` (Public Domain / UCI Machine Learning Repository), `tips.csv` (`seaborn-data` / `reshape2`, MIT/BSD), and `penguins.csv` (CC0 1.0 Public Domain).
* **Terminal Emulation Libraries:** Integrates Termux `terminal-view` and `terminal-emulator` (`v0.118.3`).
