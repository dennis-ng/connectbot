# Codebase Structure

**Analysis Date:** 2026-04-15

## Directory Layout

```
connectbot/                         # Project root
├── app/                            # Single Android application module
│   ├── build.gradle.kts            # App-level build config (Hilt, Compose, KSP, etc.)
│   ├── schemas/                    # Room schema JSON exports (version history)
│   │   └── org.connectbot.data.ConnectBotDatabase/
│   ├── locale/                     # Localization assets (playstore descriptions, fortune)
│   └── src/
│       ├── main/
│       │   ├── cpp/                # JNI C++ source (ASE exec for Local transport)
│       │   ├── java/
│       │   │   ├── com/google/ase/         # Vendored: native process exec wrapper
│       │   │   ├── de/mud/telnet/          # Vendored: Telnet protocol handler
│       │   │   ├── org/apache/harmony/     # Vendored: additional charset support
│       │   │   └── org/connectbot/         # Main application package
│       │   │       ├── ConnectBotApplication.kt  # @HiltAndroidApp entry point
│       │   │       ├── data/               # Data layer (Room, DAOs, Repositories, Migration)
│       │   │       ├── di/                 # Hilt modules
│       │   │       ├── logging/            # Timber initializer
│       │   │       ├── service/            # TerminalManager service + TerminalBridge
│       │   │       ├── transport/          # SSH/Telnet/Local transport implementations
│       │   │       ├── ui/                 # Compose UI (screens, ViewModels, navigation, theme)
│       │   │       └── util/               # Cross-cutting utilities
│       │   └── res/                # Android resources (layouts, drawables, strings, etc.)
│       ├── androidTest/            # Instrumented tests (Hilt-enabled, run on device/emulator)
│       │   └── java/org/connectbot/
│       │       ├── data/migration/ # Legacy database migration integration tests
│       │       ├── di/             # Test DI modules
│       │       └── util/           # Test utilities
│       ├── debug/                  # Debug build variant source overrides
│       └── google/                 # Google Play flavor source (util overrides)
├── gradle/
│   ├── libs.versions.toml          # Version catalog (all dependency versions)
│   └── wrapper/
├── build.gradle.kts                # Root build config
├── settings.gradle.kts             # Module declarations
└── gradle.properties               # Gradle JVM and build flags
```

## Directory Purposes

**`app/src/main/java/org/connectbot/data/`:**
- Purpose: Persistence layer — Room database, DAOs, Repositories, and legacy migration
- Contains: `ConnectBotDatabase.kt`, `DatabaseSchema.kt`, `Converters.kt`, `dao/`, `entity/`, `migration/`, repository files, JSON import/export helpers
- Key files:
  - `ConnectBotDatabase.kt` — Room `@Database` with version history and auto-migrations
  - `HostRepository.kt` — Primary repository for host configs, known hosts, port forwards
  - `PubkeyRepository.kt` — SSH key pairs and security-sensitive backup controls
  - `ColorSchemeRepository.kt` — Terminal color scheme persistence
  - `ProfileRepository.kt` — Terminal profile configs (font, encoding, color scheme)
  - `migration/DatabaseMigrator.kt` — One-time legacy SQLite → Room migration
  - `migration/LegacyHostDatabaseReader.kt` — Reads old HostDatabase format
  - `migration/LegacyPubkeyDatabaseReader.kt` — Reads old PubkeyDatabase format

**`app/src/main/java/org/connectbot/data/dao/`:**
- Purpose: Room DAO interfaces
- Contains: `HostDao.kt`, `PubkeyDao.kt`, `PortForwardDao.kt`, `KnownHostDao.kt`, `ColorSchemeDao.kt`, `ProfileDao.kt`

**`app/src/main/java/org/connectbot/data/entity/`:**
- Purpose: Room entity data classes (one file per table)
- Contains: `Host.kt`, `Pubkey.kt`, `PortForward.kt`, `KnownHost.kt`, `ColorScheme.kt`, `ColorPalette.kt`, `Profile.kt`, `KeyStorageType.kt`

**`app/src/main/java/org/connectbot/di/`:**
- Purpose: Hilt dependency injection module declarations
- Contains:
  - `AppModule.kt` — `SharedPreferences` singleton
  - `DatabaseModule.kt` — `ConnectBotDatabase` and all DAOs
  - `DispatcherModule.kt` — `CoroutineDispatchers` wrapper
  - `LoggingModule.kt` — Timber tree binding
  - `MigrationModule.kt` — `DatabaseMigrator` and readers

**`app/src/main/java/org/connectbot/service/`:**
- Purpose: Background terminal connection management, independent of UI lifecycle
- Contains:
  - `TerminalManager.kt` — Android `Service`; manages list of active `TerminalBridge` instances
  - `TerminalBridge.kt` — Per-connection bridge between transport and terminal emulator
  - `TerminalKeyListener.kt` — Keyboard input routing
  - `TerminalBridgePrompts.kt` — SSH prompts (host key verification, password)
  - `PromptManager.kt` — Coordinates prompt dialogs with `TerminalBridge`
  - `ConnectionNotifier.kt` — Foreground service notification
  - `ConnectivityMonitor.kt` — Network change monitoring
  - `Relay.kt` — Port forward relay
  - `BackupAgent.kt` / `BackupFilter.kt` — Android backup with pubkey exclusion
  - `ServiceError.kt` — Error type for service→UI error propagation

**`app/src/main/java/org/connectbot/transport/`:**
- Purpose: Protocol-specific transport implementations
- Contains:
  - `AbsTransport.kt` — Abstract base class defining transport interface
  - `Transport.kt` — Sealed/enum-like object with protocol registry (`SSH`, `Telnet`, `Local`)
  - `TransportFactory.kt` — Singleton factory; creates transports, parses URIs, finds hosts
  - `SSH.kt` — SSH transport via `org.connectbot:sshlib`
  - `Telnet.kt` — Telnet transport using vendored `de.mud.telnet`
  - `Local.kt` — Local PTY transport via JNI (`com.google.ase.Exec`)
  - `StreamSocket.kt` — Shared socket stream helper
  - `JumpHostProxyData.kt` — ProxyJump connection data

**`app/src/main/java/org/connectbot/ui/`:**
- Purpose: All Jetpack Compose UI — screens, ViewModels, navigation, theme, shared components
- Key files at root of `ui/`:
  - `MainActivity.kt` — Single activity; binds service, sets Compose content
  - `ConnectBotApp.kt` — Root composable; switches on `AppUiState`; provides `LocalTerminalManager`
  - `AppViewModel.kt` — Top-level ViewModel; migration + service binding state machine
  - `AuthenticationScreen.kt` / `MigrationScreen.kt` / `LoadingScreen.kt` — Pre-ready screens

**`app/src/main/java/org/connectbot/ui/navigation/`:**
- Purpose: Navigation graph and destination constants
- Contains:
  - `NavGraph.kt` — `ConnectBotNavHost` composable wiring all screen composables to routes
  - `NavDestinations.kt` — Route string constants and argument key constants

**`app/src/main/java/org/connectbot/ui/screens/`:**
- Purpose: Feature screens, each with a `*Screen.kt` composable and `*ViewModel.kt`
- Screen directories:
  - `hostlist/` — Main host list, connection status, import/export
  - `console/` — Active terminal console view
  - `hosteditor/` — Create/edit SSH host config
  - `pubkeylist/` + `pubkeyeditor/` — SSH key management
  - `generatepubkey/` — Key generation wizard
  - `portforwardlist/` — SSH port forward rules per host
  - `colors/` — Color scheme list and `palette_editor/` for palette editing
  - `profiles/` — Terminal profile list and editor
  - `settings/` — App preferences
  - `help/` / `hints/` / `eula/` / `contact/` — Informational screens

**`app/src/main/java/org/connectbot/ui/components/`:**
- Purpose: Reusable Compose UI components shared across screens
- Contains: `TerminalKeyboard.kt`, `BiometricPromptHelper.kt`, `PromptDialogs.kt`, `DisconnectAllDialog.kt`, `ColorPickerDialog.kt`, `RgbColorPickerDialog.kt`, `ResizeDialog.kt`, `InlinePrompt.kt`, `UrlScanDialog.kt`, `ShortcutCustomizationDialog.kt`, `EntropyGatherer.kt`, `FloatingTextInputDialog.kt`, `FontDownloadProgressDialog.kt`

**`app/src/main/java/org/connectbot/ui/common/`:**
- Purpose: Compose utility helpers shared across screens
- Contains: `ColorSchemeUtils.kt`, `FontUtils.kt`, `IconColors.kt`

**`app/src/main/java/org/connectbot/ui/theme/`:**
- Purpose: Material3 theming
- Contains: `Theme.kt`, `Color.kt`, `Typography.kt`

**`app/src/main/java/org/connectbot/util/`:**
- Purpose: Cross-cutting utilities not belonging to a specific layer
- Key files: `PubkeyUtils.kt`, `SecurePasswordStorage.kt`, `BiometricKeyManager.kt`, `Encryptor.kt`, `PreferenceConstants.kt`, `HostConstants.kt`, `PubkeyConstants.kt`, `TerminalFont.kt`, `TerminalFontCompose.kt`, `TerminalFontProvider.kt`, `LocalFontProvider.kt`, `ThemeMode.kt`, `ShortcutIconGenerator.kt`, `NotificationPermissionHelper.kt`, `ProviderLoader.kt`, `ProviderLoaderListener.kt`

**`app/src/main/java/org/connectbot/logging/`:**
- Purpose: Logging setup
- Contains: `TimberInitializer.kt`

**`app/schemas/org.connectbot.data.ConnectBotDatabase/`:**
- Purpose: Room-exported JSON schema per database version (1–7)
- Generated: Yes (by Room annotation processor)
- Committed: Yes (required for AutoMigration verification)

## Key File Locations

**Entry Points:**
- `app/src/main/java/org/connectbot/ConnectBotApplication.kt` — Application class
- `app/src/main/java/org/connectbot/ui/MainActivity.kt` — Single activity

**Configuration:**
- `app/build.gradle.kts` — Build config, all plugin and dependency declarations
- `gradle/libs.versions.toml` — Centralized version catalog
- `gradle.properties` — JVM args, feature flags

**Core Logic:**
- `app/src/main/java/org/connectbot/service/TerminalManager.kt` — Connection lifecycle
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — Per-connection state
- `app/src/main/java/org/connectbot/transport/SSH.kt` — SSH protocol implementation
- `app/src/main/java/org/connectbot/data/ConnectBotDatabase.kt` — Room DB definition
- `app/src/main/java/org/connectbot/ui/AppViewModel.kt` — App-level state machine
- `app/src/main/java/org/connectbot/ui/navigation/NavGraph.kt` — Navigation graph

**Testing:**
- `app/src/androidTest/java/org/connectbot/` — All instrumented tests
- `app/src/androidTest/resources/test_databases/` — Legacy database fixtures for migration tests

## Naming Conventions

**Files:**
- Kotlin classes: `PascalCase.kt` matching class name (e.g., `TerminalBridge.kt`)
- Screen composables: `<Feature>Screen.kt` (e.g., `HostListScreen.kt`)
- ViewModels: `<Feature>ViewModel.kt` (e.g., `HostListViewModel.kt`)
- DAOs: `<Entity>Dao.kt` (e.g., `HostDao.kt`)
- Repositories: `<Domain>Repository.kt` (e.g., `HostRepository.kt`)
- Hilt modules: `<Purpose>Module.kt` (e.g., `DatabaseModule.kt`)

**Directories:**
- Package directories: `lowercase` following reverse-domain convention (`org/connectbot/...`)
- Feature screen directories: `lowercase` matching the feature name (e.g., `hostlist/`, `pubkeyeditor/`)

## Where to Add New Code

**New Feature Screen:**
- Create directory: `app/src/main/java/org/connectbot/ui/screens/<featurename>/`
- Add `<Feature>Screen.kt` — Composable using `@HiltViewModel`-backed ViewModel
- Add `<Feature>ViewModel.kt` — `@HiltViewModel` class with `*UiState` data class
- Register route in `app/src/main/java/org/connectbot/ui/navigation/NavDestinations.kt`
- Add `composable(...)` entry in `app/src/main/java/org/connectbot/ui/navigation/NavGraph.kt`

**New Reusable UI Component:**
- Add to `app/src/main/java/org/connectbot/ui/components/`

**New Database Entity/Table:**
- Add entity: `app/src/main/java/org/connectbot/data/entity/<Entity>.kt`
- Add DAO: `app/src/main/java/org/connectbot/data/dao/<Entity>Dao.kt`
- Register entity and DAO in `app/src/main/java/org/connectbot/data/ConnectBotDatabase.kt`
- Expose DAO in `app/src/main/java/org/connectbot/di/DatabaseModule.kt`
- Add Repository if domain warrants: `app/src/main/java/org/connectbot/data/<Domain>Repository.kt`
- Increment database version and add AutoMigration or manual migration

**New Transport Protocol:**
- Implement `AbsTransport` subclass in `app/src/main/java/org/connectbot/transport/`
- Register in `Transport` sealed object / enum in `app/src/main/java/org/connectbot/transport/Transport.kt`

**Utilities:**
- Shared helpers with no layer ownership: `app/src/main/java/org/connectbot/util/`
- UI-only Compose helpers: `app/src/main/java/org/connectbot/ui/common/`

**Tests:**
- Instrumented tests: `app/src/androidTest/java/org/connectbot/`

## Special Directories

**`app/schemas/`:**
- Purpose: Room schema exports for AutoMigration verification and migration history
- Generated: Yes (KSP annotation processing)
- Committed: Yes

**`app/locale/`:**
- Purpose: Play Store listing descriptions and other non-res locale files
- Generated: No
- Committed: Yes

**`app/src/google/`:**
- Purpose: Google Play flavor-specific source overrides (e.g., `util/` classes)
- Generated: No
- Committed: Yes

**`app/src/debug/`:**
- Purpose: Debug build variant source overrides
- Generated: No
- Committed: Yes

**`.planning/`:**
- Purpose: GSD planning and analysis documents
- Generated: No (human/AI authored)
- Committed: Yes

---

*Structure analysis: 2026-04-15*
