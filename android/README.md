# Factory Audit (Android — Kotlin / Jetpack Compose)

**Factory Audit** is an offline-first Android application built for factory floor managers and auditors to track client lot intake (`Lots Sent`), processing progress (`Lots Processed`), pending work (`Lots Pending`), and an immutable, append-only audit trail.

## Features

- **Zero-Login Viewer Mode**: Launches directly into the reactive Client List & Dashboard summary so floor staff can inspect progress immediately.
- **Encrypted Admin Mode**:
  - 4–6 digit PIN hashed with PBKDF2-HMAC-SHA256 + 16-byte random salt stored in `EncryptedSharedPreferences` (`AES256_GCM` / `AES256_SIV`).
  - 30-second lockout after 5 consecutive wrong attempts.
  - In-memory admin session (automatically resets to Viewer on app restart).
  - Change PIN flow (requires current PIN verification) and Logout confirmation dialog.
- **Client Management & Dynamic Lot Tracking**:
  - Create, edit, and soft-delete clients with duplicate firm+person protection.
  - Atomic Room `@Transaction` lot updates (`0 <= lotsProcessed <= lotsSent`, `lotsSent >= lotsProcessed`) with live DB concurrency safety.
  - Rapid `−1 / +1` stepper with long-press repeat, tap-to-type exact count, and a 1.5s debounce window so rapid taps coalesce into a single audit entry.
  - `Update Lots` bottom sheet with optional audit note and live pending/status preview.
- **Global Audit Log (Strictly Read-Only)**:
  - Paging 3 + Room backed timeline sorted newest first, including historical records for soft-deleted clients via the `clientName` snapshot.
  - Combinable filters (Client, Action Type, Date Range presets + Custom DateRangePicker) with removable active filter chips and Clear All.
- **Admin-Only CSV & Client Confirmation PDF Export**:
  - Exports **Clients CSV** and **Filtered Audit Log CSV** with UTF-8 BOM (`\uFEFF`) for clean Excel/Sheets opening, RFC 4180 escaping (commas, quotes, newlines), and spreadsheet formula neutralization.
  - Generates multi-page **Client-Wise Lot Confirmation PDF** reports (client info, lot KPI summary, progress bar, full client lot history table, and dual signatory confirmation block), automatically saving a copy to `Downloads/FactoryAudit/` (Android 10+) and opening the Android Share Sheet via `FileProvider` for sending to clients.
- **Release Hardening**:
  - R8 code shrinking + resource shrinking enabled in `release`.
  - `android:allowBackup="false"` with explicit exclusions for `factory_audit_secure_prefs.xml` and `factory_audit.db*` in `backup_rules.xml` and `data_extraction_rules.xml`.

## Architecture

```
+-------------------------------------------------------------------+
|                        UI Layer (Compose M3)                      |
|  ClientListScreen  ClientDetailScreen  ClientFormScreen           |
|  AuditLogScreen    AdminLoginScreen    ChangePinScreen            |
|          |                  |                   |                 |
|     ViewModels (+ SavedStateHandle for config/process death)      |
+-------------------------------+-----------------------------------+
                                |
                                v
+-------------------------------------------------------------------+
|                          Domain Layer                             |
|  LotRules (pure invariants)    CsvFormatter (UTF-8 BOM, RFC 4180) |
|  Use Cases (admin-guarded):                                       |
|   CreateClient, UpdateClient, DeleteClient, ObserveClients,       |
|   SetLotsProcessed, AdjustLotsProcessed, SetLotsSent,             |
|   ExportClientsCsv, ExportAuditLogCsv                             |
+-------------------------------+-----------------------------------+
                                |
                                v
+-------------------------------------------------------------------+
|                           Data Layer                              |
|  RoomDatabase (ClientDao, read-only AuditLogDao + PagingSource)   |
|  EncryptedAdminAuthRepository (EncryptedSharedPreferences PBKDF2) |
|  AndroidCsvFileExporter (cache/exports + FileProvider URI)        |
+-------------------------------------------------------------------+
```

## Setup & Prerequisites

1. **Android Studio**: Ladybug (2024.2) or newer.
2. **JDK**: Java 17 (configured via Gradle toolchain).
3. **Android SDK**: `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`.
4. Open the `/android` directory in Android Studio and let Gradle sync via `gradle/libs.versions.toml`.

## Build Commands

```bash
# Build signed/minified release APK or App Bundle locally
./gradlew assembleRelease
./gradlew bundleRelease
```

## Cloud APK Build (GitHub Actions — No Android Studio Needed)

This repository includes `.github/workflows/build-android-apk.yml`, which compiles the Android app in the cloud on every push to `main` (or manually from the **Actions** tab):

1. Push this project to a GitHub repository.
2. Open the **Actions** tab → **Build Factory Audit Android APK** → click the latest run (or **Run workflow**).
3. Under **Artifacts**, download **`FactoryAudit-installable-apk`** to install directly on your Android device.

### Optional: Signed Play Store Release Builds
To automatically produce a Play Store–ready signed APK & AAB (`FactoryAudit-release-signed`), add these four repository secrets in GitHub (**Settings → Secrets and variables → Actions**):

- `ANDROID_KEYSTORE_BASE64` — base64-encoded `.jks` keystore file (`base64 -w 0 release.jks`)
- `ANDROID_KEYSTORE_PASSWORD` — keystore password
- `ANDROID_KEY_ALIAS` — key alias
- `ANDROID_KEY_PASSWORD` — key password

