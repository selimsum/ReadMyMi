# ReadMyMi 🌡️💧

[![Android Platform](https://img.shields.io/badge/Platform-Android-3DDC84.svg?style=flat-square&logo=android)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.0-7F52FF.svg?style=flat-square&logo=kotlin)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4.svg?style=flat-square&logo=jetpackcompose)](https://developer.android.com/jetpack/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg?style=flat-square)](LICENSE)

**ReadMyMi** is a modern, lightweight, and battery-efficient Android application designed to scan, parse, display, and record environmental data from Bluetooth Low Energy (BLE) temperature and humidity sensors. 

It runs passively as a foreground service to provide real-time updates and historical graphs without draining your battery or needing permanent cloud connectivity.

> [!IMPORTANT]  
> **Disclaimer:** This project is an independent open-source tool and is not affiliated with, authorized, sponsored, or in any way officially connected to Xiaomi Inc. or any of its affiliates. "Xiaomi" and "Mijia" are trademarks of Xiaomi Inc.

---

## ✨ Features

- 📶 **Passive BLE Scanning:** Background scanning using an Android Foreground Service to automatically detect and log sensor broadcasts.
- 🧩 **Multi-protocol Parser:** Out-of-the-box support for popular open and proprietary BLE sensor advertising formats:
  - **BTHome** (v1/v2 - unencrypted temperature, humidity, voltage, and battery percentages)
  - **ATC** (Custom custom firmware formats for Mijia LYWSD03MMC sensors, e.g., puzankov/atc1441)
  - **Xiaomi Mijia** (Standard advertising payloads for temperature/humidity/battery)
- 📊 **Rich Dashboard:** Historical temperature and humidity trend charts (via HelloCharts).
- 🧱 **Home Screen Widgets:** Two Material You widgets built with Jetpack Glance — a resizable *Sensor reading* widget (2x2 → 4x4) and a *24-hour trend* widget (4x2+) with a temperature sparkline. Both follow dynamic color and dark theme, and refresh as readings arrive.
- 💾 **Local History:** Offline-first local database storage powered by **Room DB** so your environmental history stays on your device by default.
- ☁️ **Optional MQTT Publishing (Opt-In):** Publish live thermometer readings and offline backfills over TLS (`mqtts`, port 8883) to an EMQX Cloud Serverless or compatible MQTT broker. Off by default, requires explicit user consent, stores credentials in Android Keystore-encrypted storage, and buffers unsent readings in a Room outbox during outages.
- ⏳ **Direct History Downloading:** Remotely fetch stored logs directly from compatible custom BLE sensors.
- ⚙️ **Customizable Settings:** Define time filters, temperature units (Celsius/Fahrenheit), view sensor connection states, and clear caches.

---

## 🛠️ Tech Stack & Architecture

- **Core Language:** Kotlin
- **UI Framework:** Jetpack Compose (Material 3)
- **Database:** Android Room Persistence Library
- **Background Processing:** Android Foreground Services with notification channels
- **Dependency Management:** Gradle (Groovy DSL)
- **Concurrency:** Kotlin Coroutines & Flow

---

## 🚀 Getting Started

### Prerequisites

- Android Studio with Android SDK 36 installed
- A physical Android device running Android 12 (API 31) or newer, with Bluetooth Low Energy (BLE) support

### Compilation & Installation

1. **Clone the repository:**
   ```bash
   git clone https://github.com/selimsum/ReadMyMi.git
   cd ReadMyMi
   ```

2. **Build the project:**
   Use Gradle to build the debug APK:
   ```bash
   ./gradlew assembleDebug
   ```

3. **Run on Device:**
   Connect your Android device via USB debugging and run:
   ```bash
   ./gradlew installDebug
   ```

---

## 📂 Project Structure

```
ReadMyMi/
├── app/
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/example/readmymi/
│   │   │   │   ├── data/                 # Database entities, outbox, and DAOs (Room)
│   │   │   │   ├── mqtt/                 # Optional TLS MQTT publisher, Keystore store, backoff, serializer
│   │   │   │   ├── ui/                   # Jetpack Compose screens (Dashboard, Settings, History)
│   │   │   │   ├── MainActivity.kt       # Application entry point
│   │   │   │   ├── MainViewModel.kt      # State management and service controls
│   │   │   │   ├── BluetoothSensorManager.kt # Core BLE scanning and reading logic
│   │   │   │   ├── SensorParser.kt       # BLE advertising packet parser
│   │   │   │   └── SensorForegroundService.kt # Foreground service for background tracking
│   │   │   └── res/                      # Android resources
│   │   └── test/                         # Unit tests for parsers and business logic
│   └── build.gradle                      # Module-level Gradle configuration
├── build.gradle                          # Project-level Gradle configuration
└── settings.gradle                       # Gradle project settings
```

---

## 🧪 Running Tests

The project includes unit tests for data parsers, preference managers, and utilities. You can execute them via command line:

```bash
./gradlew test
```

CI runs the unit tests and a debug build on every push and pull request.

---

## 📦 Releases & Versioning

ReadMyMi publishes a new GitHub Release automatically whenever the version is bumped and pushed to the `main` branch.

### How it works:
1. When `versionName` in `app/build.gradle` is updated (e.g., from `1.7.0` to `1.7.1`) and pushed to `main`, the GitHub Actions release workflow:
   - Verifies all unit tests pass.
   - Compiles both release and debug APKs (`ReadMyMi-v<version>.apk`, `ReadMyMi-v<version>-debug.apk`).
   - Computes SHA256 checksums (`sha256sums.txt`).
   - Automatically creates the Git tag `v<version>`.
   - Publishes the GitHub Release with automated changelog release notes and attaches the APKs.
2. Pushing a Git tag directly (`git push origin v<version>`) or manually triggering the **Publish Release** workflow in the Actions tab also triggers a release.

### Bumping the version:

You can bump the version and trigger a release with one command:

**On Windows (PowerShell):**
```powershell
# Bump patch version (e.g. 1.7.0 -> 1.7.1), commit, and push:
.\bump-version.ps1 -Patch -Commit -Push

# Or bump minor (e.g. 1.7.0 -> 1.8.0):
.\bump-version.ps1 -Minor -Commit -Push

# Or set an explicit version:
.\bump-version.ps1 1.7.1 -Commit -Push
```

**On Linux / macOS (Bash):**
```bash
# Bump patch version, commit, and push:
./bump-version.sh --patch --push

# Or bump minor:
./bump-version.sh --minor --push

# Or set an explicit version:
./bump-version.sh 1.7.1 --push
```

---

## 🔐 Permissions & Privacy

ReadMyMi runs **offline-first by default**. When optional MQTT publishing is disabled (the default), no network connections are made and all readings stay strictly on your device in Room.

Permissions declared in `AndroidManifest.xml`:

- `BLUETOOTH_SCAN` (declared `neverForLocation`) and `BLUETOOTH_CONNECT` — discover and read sensor advertisements. No location permission is requested or required.
- `POST_NOTIFICATIONS` — ongoing scanner status and threshold alerts.
- `FOREGROUND_SERVICE` with the `connectedDevice` type — keeps the scanner (and optional MQTT client) running reliably in the background.
- `INTERNET` and `ACCESS_NETWORK_STATE` — used **only** when you explicitly opt in and enable MQTT publishing in Settings to connect over TLS (`mqtts`, port 8883) to your configured broker and detect connectivity changes.
- `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` — optional user-initiated exemption from Android Doze so 24/7 background MQTT keepalive is not throttled.

### MQTT Security & Credentials

- **Explicit Opt-In:** MQTT publishing is disabled by default and requires explicit user consent during onboarding or before enabling in Settings.
- **Encrypted Credentials:** Broker username, password, and any custom CA certificate PEM are encrypted at rest with **Android Keystore** (AES-256-GCM) in a dedicated preferences file excluded from Android Auto Backup (`ReadMyMiMqttSecrets`), and are never logged.
- **TLS 1.2 / 1.3:** Connects over `ssl://` (port 8883) with hostname verification enabled, supporting system CAs or an imported/pasted X.509 CA PEM bundle.

### MQTT Wire Contract

Default topic prefix: `readmymi` (configurable). `<MAC>` is uppercase, colon-separated (e.g. `AA:BB:CC:DD:EE:FF`).

1. `readmymi/<MAC>/state` — QoS 1, `retained = true` (throttled ~1/min/device, never publishes cached/old readings):
   ```json
   {"mac":"AA:BB:CC:DD:EE:FF","temp_c":22.35,"hum":43.2,"batt":87,"ts":1733760000000,"cached":false}
   ```
2. `readmymi/<MAC>/history` — QoS 1, `retained = false` (chronological backfill after outages, chunked under 1 MB):
   ```json
   [{"ts":1733760000000,"temp_c":22.35,"hum":43.2,"batt":87}]
   ```
3. `readmymi/status` — QoS 1, `retained = true`:
   - On connect: `{"online":true,"ts":1733760000000}`
   - Last Will & Testament (unexpected disconnect): `{"online":false,"ts":1733760000000,"lwt":true}`
   - Clean disconnect: `{"online":false,"ts":1733760000000}`

---

## 📝 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.
