# Supreme ON — Android Device Intelligence Platform

Supreme ON is an offline-first Android device intelligence application built with Kotlin, Jetpack Compose (Material 3), Room SQLite, and native Android monitoring APIs.

## Package & Build Identity
- **Application Name:** Supreme ON
- **Application ID:** `com.aistudio.supremeon.xkqmvp`
- **Namespace:** `com.example`
- **Min / Target / Compile SDK:** 24 / 36 / 36

## Core Subsystems
1. **Single-App Foreground & Screen-Time Attribution (`monitoring/ForegroundAttributionCoordinator.kt`, `service/SupremeAccessibilityService.kt`)**
   - Accessibility-first foreground detection + `UsageEvents` reconciliation without double counting.
   - Strict screen-off boundary isolation: foreground attribution pauses at `ACTION_SCREEN_OFF`, and device-level standby discharge is never attributed to apps.
2. **Battery Monitoring, Sessions & Health (`monitoring/BatteryMonitorEngine.kt`)**
   - `BatteryManager` live telemetry (%, remaining charge mAh, current mA, voltage V, power W, temperature °C, cycle count when exposed).
   - Configurable 1–60s sampling + adaptive low-power screen-off sampling.
   - 2-minute logical session continuation, charging plateau exclusion, trapezoidal energy integration, and permanent compressed session profiles.
   - Capacity estimation requiring >= 20 percentage-point delta with IQR outlier filtering across latest 100 charging/discharging sessions and rolling 60-day estimates.
3. **Permanent Local SQLite Storage & Aggregation (`data/db/*`, `monitoring/AggregationAndCleanupEngine.kt`)**
   - Room SQLite schema with indexed tables, foreign keys, and versioned migrations.
   - Transactional, idempotent hourly & daily aggregation with safe 24-hour raw-data cleanup.
   - SHA-256 verified ZIP backup & restore and independent per-subsystem history deletion (`data/BackupAndDataManager.kt`).
4. **Network & USB Monitoring (`monitoring/NetworkMonitorEngine.kt`, `monitoring/UsbMonitorEngine.kt`)**
   - Native `NetworkStatsManager` + `ConnectivityManager` (no VPN interception) with billing-cycle tracking.
   - Event-driven USB attach/detach tracking, descriptor classification, serial/path identity notes, independent external power tracking, and SAF CSV export.
5. **Floating Overlays (`service/FloatingOverlayService.kt`)**
   - 4-mode draggable Floating Timer (Modes A/B/C/D with 2-second tap-and-hold activation for Mode D) + customizable Floating Information Window with corner rotation and pass-through mode.

## Build & Test Instructions
- **Build Debug APK:** `gradle assembleDebug`
- **Run Unit & Robolectric Tests:** `gradle :app:testDebugUnitTest`
