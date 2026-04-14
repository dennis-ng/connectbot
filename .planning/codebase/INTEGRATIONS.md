# External Integrations

**Analysis Date:** 2026-04-15

## Network Protocols (Core Feature)

**SSH:**
- Library: `org.connectbot:sshlib` 2.2.45 (Trilead SSH2 fork)
- Implementation: `app/src/main/java/org/connectbot/transport/SSH.kt`
- Features: Password auth, pubkey auth (RSA/DSA/ECDSA/Ed25519), keyboard-interactive, SSH agent forwarding, local/dynamic port forwarding, ProxyJump (jump hosts), host key verification
- Key exchange, signing, and fingerprint classes pulled from `com.trilead.ssh2.*` packages

**Telnet:**
- Library: `de.mud.telnet.TelnetProtocolHandler` (embedded Java source at `app/src/main/java/de/mud/telnet/TelnetProtocolHandler.java`)
- Implementation: `app/src/main/java/org/connectbot/transport/Telnet.kt`

**Local (shell):**
- Implementation: `app/src/main/java/org/connectbot/transport/Local.kt`
- Uses Android `com.google.ase.Exec` (embedded at `app/src/main/java/com/google/ase/Exec.java`) for native process execution via JNI

## TLS / Cryptography Providers

**OSS Flavor:**
- Conscrypt Android 2.5.3 (`org.conscrypt:conscrypt-android`)
- Installed as JCE security provider at app startup via `app/src/main/java/org/connectbot/util/ProviderLoaderListener.kt`

**Google Flavor:**
- Google Play Services ProviderInstaller (`com.google.android.gms:play-services-basement` 18.10.0)
- Same effect: replaces default Android TLS with Conscrypt-backed provider

## Data Storage

**Database:**
- Type: SQLite via Room 2.8.4
- Database name: `connectbot.db`
- Schema version: 7
- Definition: `app/src/main/java/org/connectbot/data/ConnectBotDatabase.kt`
- Tables: `hosts`, `pubkeys`, `port_forwards`, `known_hosts`, `color_schemes`, `color_palette`, `profiles`
- DAOs: `app/src/main/java/org/connectbot/data/dao/` (HostDao, PubkeyDao, PortForwardDao, KnownHostDao, ColorSchemeDao, ProfileDao)
- Repositories: `app/src/main/java/org/connectbot/data/` (HostRepository, PubkeyRepository, ProfileRepository, ColorSchemeRepository, LogRepository)
- Migration path: Legacy SQLite DBs (`HostDatabase`, `PubkeyDatabase`) migrated by `app/src/main/java/org/connectbot/data/migration/` (LegacyHostDatabaseReader, LegacyPubkeyDatabaseReader, DatabaseMigrator)

**File Storage:**
- Local filesystem only; host config import/export via JSON (`app/src/main/java/org/connectbot/data/HostConfigJson.kt`, `SchemaBasedExporter.kt`)
- Export schema assets generated at build time to `app/build/generated/exportSchema/export_schema.json`

**Preferences:**
- Android SharedPreferences via `PreferenceManager.getDefaultSharedPreferences()`
- Provided as singleton via `app/src/main/java/org/connectbot/di/AppModule.kt`
- Constants defined in `app/src/main/java/org/connectbot/util/PreferenceConstants.kt`

**Caching:**
- In-memory font cache: `ConcurrentHashMap` inside `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt`

## Authentication & Security

**Android Keystore (Biometric-protected SSH keys):**
- Provider: `AndroidKeyStore` JCE provider (hardware-backed TEE/StrongBox)
- Implementation: `app/src/main/java/org/connectbot/util/BiometricKeyManager.kt`
- Supports RSA (2048/3072/4096-bit) and EC (P-256/P-384/P-521) keys
- Keys require biometric authentication before each signing operation (30-second validity window)
- Keys are invalidated when new biometrics are enrolled
- UI: `app/src/main/java/org/connectbot/ui/components/BiometricPromptHelper.kt`
- Auth screen: `app/src/main/java/org/connectbot/ui/AuthenticationScreen.kt`

**Biometric API:**
- Library: `androidx.biometric:biometric-ktx` 1.4.0-alpha02
- Used by `BiometricKeyManager` to present fingerprint/face prompts during SSH key sign operations

**Encrypted key storage:**
- Password-encrypted pubkey blobs stored in Room database
- Implementation: `app/src/main/java/org/connectbot/util/Encryptor.kt`, `SecurePasswordStorage.kt`
- Backup control: `app/src/main/java/org/connectbot/service/BackupAgent.kt` filters pubkeys marked `allowBackup=false`

**SSH Host Key Verification:**
- Known hosts stored in `known_hosts` Room table
- Managed via `KnownHostDao` and verified during SSH connection in `SSH.kt`

## Font Downloads

**Google Fonts API (google flavor only):**
- Provider authority: `com.google.android.gms.fonts`
- Implementation: `app/src/main/java/org/connectbot/util/TerminalFontProvider.kt`
- Uses `androidx.core.provider.FontsContractCompat` / `FontRequest` to fetch monospace fonts by name
- Fonts cached in-memory after first load
- Requires Google Play Services (`com.google.android.gms`)
- Certificates validated via `R.array.com_google_android_gms_fonts_certs`
- Fallback: `Typeface.MONOSPACE` when provider unavailable or font load fails

## Monitoring & Observability

**Logging:**
- Library: Timber 5.0.1
- Initialized in `app/src/main/java/org/connectbot/ConnectBotApplication.kt` via `TimberInitializer`
- Trees planted via Hilt multibinding in `app/src/main/java/org/connectbot/logging/`
- Debug builds: `LocalTree.kt` logs to logcat
- Release builds: no crash reporting service integrated

**Error Tracking:**
- None detected (no Crashlytics, Sentry, or similar SDK)

**Coverage:**
- Jacoco coverage reports generated during debug builds
- Coveralls integration uploads to coveralls.io (configured in `app/build.gradle.kts`)

## CI/CD & Deployment

**Hosting:**
- GitHub Releases (unsigned APK/AAB artifacts published automatically)
- Google Play (google flavor AAB; signing performed by remote webhook signer)

**CI Pipeline:**
- GitHub Actions (`.github/workflows/ci.yml`)
- Triggers: push to `main`, version tags (`v*.*.*`), pull requests, scheduled (every 3 days)
- Steps: build (`./gradlew build bundle`), instrumented tests on API 29 emulator (`./gradlew connectedCheck`), artifact upload, GitHub Release creation (draft), remote signing webhook

**Signing:**
- CI calls a remote signer webhook (`secrets.SIGNER_WEBHOOK_URL`) after upload to GitHub Releases
- Release signing config reads from Gradle properties: `keystoreFile`, `keystorePassword`, `keystoreAlias`

**Translations:**
- Separate workflow: `.github/workflows/export-po-files.yml` and `.github/workflows/translations-import.yml`
- `translations/` module and `TRANSLATIONS_ONLY` env variable gate the translations-only build

## Webhooks & Callbacks

**Incoming:**
- SSH/Telnet/Local URI scheme handling via `android.intent.action.VIEW` and `android.intent.action.PICK` intent filters in `AndroidManifest.xml` (schemes: `ssh://`, `telnet://`, `local://`)

**Outgoing:**
- Remote signing webhook called from CI (`secrets.SIGNER_WEBHOOK_URL`) on push to main/tag

## Android System Integrations

**Android Backup:**
- `app/src/main/java/org/connectbot/service/BackupAgent.kt` implements custom backup/restore logic filtering sensitive pubkeys

**Connectivity Monitoring:**
- `app/src/main/java/org/connectbot/service/ConnectivityMonitor.kt` observes network state changes to manage SSH connection lifecycle

**Foreground Service:**
- `app/src/main/java/org/connectbot/service/TerminalManager.kt` runs as a foreground service (`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_REMOTE_MESSAGING` permissions) to keep SSH connections alive

**Notifications:**
- `app/src/main/java/org/connectbot/service/ConnectionNotifier.kt` manages persistent notification while connections are active (requires `POST_NOTIFICATIONS` permission on API 33+)

**Audio / Haptics:**
- Terminal bell: `MediaPlayer` + `Vibrator`/`VibratorManager` used in `TerminalManager.kt`

**File Manager Integration:**
- `app/src/main/java/org/openintents/intents/FileManagerIntents.java` (embedded) supports OI File Manager intent for key import

---

*Integration audit: 2026-04-15*
