<!-- GSD:project-start source:PROJECT.md -->
## Project

**ConnectBot Enhancements: Nerd Font + Mouse Events**

Enhancements to ConnectBot (Android SSH/Telnet client) to bundle the Meslo LG S Nerd Font as the default terminal font — enabling Powerlevel10k glyphs out of the box — and to forward touch-based mouse events (scroll and left-click) to the remote terminal so tools like tmux, nano, and mc respond to screen interaction.

**Core Value:** Touch interactions on the terminal screen translate into the mouse events that remote applications expect, and Nerd Font glyphs render correctly without external font installation.

### Constraints

- **Android**: minSdk 24, targetSdk 35, compileSdk 36
- **Font asset size**: Meslo LG S Nerd Font TTF files will increase APK size (~1-2MB)
- **termlib dependency**: Mouse escape sequences must be written to the terminal stream without modifying the external termlib library
- **Coordinate mapping**: Tap position must be translated from screen pixels to terminal row/column for accurate click targeting
<!-- GSD:project-end -->

<!-- GSD:stack-start source:codebase/STACK.md -->
## Technology Stack

## Languages
- Kotlin 2.3.20 - All new application code (`app/src/main/java/org/connectbot/**/*.kt`)
- Java 17 (source/target compatibility) - Legacy embedded libraries (`de/mud/`, `org/keyczar/`, `org/apache/`, `com/google/ase/`)
- C/C++ (NDK via CMake) - Native build configured via `app/CMakeLists.txt` with abiFilters: x86, x86_64, armeabi-v7a, arm64-v8a
## Runtime
- Android (minSdk 24, targetSdk 35, compileSdk 36)
- JVM Target: JVM 17
- Gradle with Kotlin DSL (`build.gradle.kts`, `settings.gradle.kts`)
- Version catalog: `gradle/libs.versions.toml`
- Lockfile: Gradle wrapper (`gradlew`/`gradlew.bat`) — no dependency lock file
## Frameworks
- Android SDK 36 - Platform
- Jetpack Compose BOM 2026.03.01 - Declarative UI (`app/src/main/java/org/connectbot/ui/**`)
- Jetpack Compose Material3 1.5.0-alpha17 - Design system
- Hilt 2.59.2 (Dagger) - Dependency injection (`app/src/main/java/org/connectbot/di/`)
- Room 2.8.4 - SQLite ORM/persistence (`app/src/main/java/org/connectbot/data/`)
- Kotlin Coroutines 1.10.2 - Async/concurrency
- Navigation Compose 2.9.7 - Screen routing (`app/src/main/java/org/connectbot/ui/navigation/`)
- Lifecycle ViewModel Compose 2.10.0 - ViewModel integration
- JUnit 4.13.2 - Unit test runner
- Robolectric 4.16.1 - Android unit tests without emulator
- Mockito 5.23.0 + mockito-kotlin 6.3.0 - Mocking
- AssertJ 3.27.7 - Fluent assertions
- Espresso 3.7.0 - UI instrumentation tests
- Compose UI Test (JUnit4) - Compose UI testing
- Android Test Orchestrator 1.6.1 - Test isolation
- Android Gradle Plugin 9.1.1
- KSP 2.3.6 (Kotlin Symbol Processing) - Code generation for Room/Hilt
- Spotless 8.4.0 + ktlint 1.8.0 - Code formatting/linting
- ErrorProne 2.49.0 - Static analysis for Java
- App Versioning 1.5.0 (git-tag based) - Automatic version code/name from git tags
- EasyLauncher 6.4.1 - Debug build icon overlays
- Jacoco 0.8.10 + jacoco-android 0.2.1 - Code coverage
- Coveralls 2.12.2 - Coverage reporting
- Ben-Manes Versions 0.53.0 - Dependency update checking
## Key Dependencies
- `org.connectbot:sshlib` 2.2.45 - Trilead SSH2 library (ConnectBot fork); handles all SSH protocol, port forwarding, key exchange. Used extensively in `app/src/main/java/org/connectbot/transport/SSH.kt`
- `org.connectbot:termlib` 0.0.29 - Terminal emulation library; drives the console screen rendering
- `org.conscrypt:conscrypt-android` 2.5.3 (oss flavor) - Open-source TLS provider replacing default Android TLS
- `com.google.android.gms:play-services-basement` 18.10.0 (google flavor) - Google Play Services TLS provider (ProviderInstaller)
- `com.jakewharton.timber:timber` 5.0.1 - Logging facade; initialized via `app/src/main/java/org/connectbot/logging/TimberInitializer.kt`
- `androidx.biometric:biometric-ktx` 1.4.0-alpha02 - Biometric authentication for SSH key protection
- `androidx.core:core-ktx` 1.18.0 - Android KTX extensions
- `androidx.appcompat:appcompat` 1.7.1 - Backwards compatibility
- `androidx.recyclerview:recyclerview` 1.4.0 - Legacy list views (some screens still use RecyclerView)
- `androidx.preference:preference` 1.2.1 - Settings screen
- `com.google.android.material:material` 1.13.0 - Material Design components (legacy Views)
- `androidx.media3:media3-common-ktx` 1.10.0 - Media utilities (used for sound/bell)
## Configuration
- No `.env` files; configuration is stored in Android SharedPreferences at runtime
- Signing config loaded from Gradle properties: `keystoreFile`, `keystorePassword`, `keystoreAlias` (not committed)
- Build flavor controls TLS provider: `oss` (Conscrypt open source) vs `google` (Play Services)
- Build flavor controls downloadable fonts: `google` flavor enables `HAS_DOWNLOADABLE_FONTS = true`
- `app/build.gradle.kts` - App module build config
- `gradle/libs.versions.toml` - Central version catalog
- `gradle.properties` - JVM args, AndroidX flags, configuration cache enabled
- `app/CMakeLists.txt` - NDK native build
- `app/proguard.cfg`, `app/proguard-debug.cfg`, `app/proguard-tests.cfg` - ProGuard rules
- `app/lint.xml` - Lint rule overrides
- Jacoco: `jacocoVersion=0.8.10` in `gradle.properties`
## Product Flavors
- **oss** - Uses open-source Conscrypt TLS; no Google Play Services dependency; no downloadable fonts. Produces `app-oss-release-unsigned.apk`
- **google** - Uses Google Play Services for TLS (ProviderInstaller); enables Google Fonts API for downloadable terminal fonts. Produces `app-google-release-unsigned.apk` and `app-google-release.aab`
## Platform Requirements
- JDK 17 (Zulu distribution used in CI)
- Android SDK with cmdline-tools
- NDK for native build
- Android 7.0+ (API 24)
- Deployed to GitHub Releases (unsigned APK/AAB) and then Google Play (google flavor)
<!-- GSD:stack-end -->

<!-- GSD:conventions-start source:CONVENTIONS.md -->
## Conventions

## Naming Patterns
- Screen composables: `PascalCase` with `Screen` suffix — `HostListScreen.kt`, `PubkeyEditorScreen.kt`
- ViewModels: `PascalCase` with `ViewModel` suffix — `HostListViewModel.kt`, `PaletteEditorViewModel.kt`
- Entities: `PascalCase` plain noun — `Host.kt`, `Pubkey.kt`, `ColorScheme.kt`
- DAOs: `PascalCase` with `Dao` suffix — `HostDao.kt`, `PortForwardDao.kt`
- Repositories: `PascalCase` with `Repository` suffix — `HostRepository.kt`, `ColorSchemeRepository.kt`
- DI modules: `PascalCase` with `Module` suffix — `AppModule.kt`, `DatabaseModule.kt`
- Dialogs: `PascalCase` with `Dialog` suffix — `ColorPickerDialog.kt`, `PortForwardEditorDialog.kt`
- camelCase throughout
- Composable functions: PascalCase (exempted from ktlint `function-naming` by `ktlint_function_naming_ignore_when_annotated_with = Composable`)
- Private backing flow names: `_camelCase` prefix for `MutableStateFlow` — `_uiState`, `_errorState`
- camelCase for local variables and properties
- `SCREAMING_SNAKE_CASE` for top-level constants and `companion object` constants
- Property naming rules are disabled for backing property convention (`_uiState` / `uiState` pairs)
- Data classes for UI state: `HostListUiState`, `ImportResult`, `ExportResult`
- Sealed classes for domain events/errors: `ServiceError` with `data class` subclasses
- Enums: PascalCase class, SCREAMING_SNAKE_CASE values — `ConnectionState.CONNECTED`, `ExportFormat.OPENSSH`
## Code Style
- Spotless plugin with ktlint 1.8.0 enforced via `./gradlew spotlessApply`
- Code style: `android_studio` (`ij_kotlin_imports_layout` applied)
- Max line length: disabled (no hard limit enforced)
- KDoc linting disabled (`ktlint_standard_kdoc = disabled`)
- Compose-specific rules via `io.nlopez.compose.rules:ktlint:0.5.7`
- Error Prone (Java) via `net.ltgt.gradle.errorprone` plugin
- Kotlin: ktlint via Spotless (no separate detekt)
- Spotless ratchets from `origin/main` — only changed files are enforced in CI
- Google Java Format applied to `app/src/main/java/org/connectbot/**/*.java`
## Import Organization
## License Headers
## ViewModel Pattern
## Error Handling
- ViewModels catch `Exception` broadly and set `error` in UiState via `_uiState.update { it.copy(error = ...) }`
- Service-layer errors use the `ServiceError` sealed class (`app/src/main/java/org/connectbot/service/ServiceError.kt`) and propagate via `SharedFlow`
- `clearError()` function on ViewModels resets the error state to null
- Repositories use `withContext(dispatchers.io)` for all DB operations; exceptions propagate to caller
## Logging
- `Timber.d(...)` — debug lifecycle events, connection state changes
- `Timber.e(e, ...)` — exceptions with message (`Timber.e(e, "Failed to import key")`)
- Use string templates directly: `Timber.d("onServiceConnected: manager=$manager")`
- No `Log.*` Android SDK calls; all logging goes through Timber
## Comments
- KDoc on public repository methods and repository parameters is standard
- KDoc on private helpers is optional but common
- `// TODO:` comments are used for known gaps (primarily in `service/` layer for terminal features)
- Inline comments explain non-obvious business logic (e.g., negative ID convention for built-in color schemes)
## Function Design
- `suspend fun` for async DB operations — return value directly
- Flow-returning functions named `observe*` — `observeHosts()`, `observeAllSchemes()`
- Boolean return on operations that may fail: `renameScheme(...): Boolean`
- Blocking wrappers named `*Blocking` for Java interop: `getColorsForSchemeBlocking()`
## Dependency Injection
- `@HiltViewModel` + `@Inject constructor` on ViewModels
- `@Singleton` scope on repositories and key services
- `@Module` + `@InstallIn(SingletonComponent::class)` for modules
- `CoroutineDispatchers` data class injected everywhere for testability (`app/src/main/java/org/connectbot/di/DispatcherModule.kt`)
- `@ApplicationContext` qualifier for context injection
## Room Entity Conventions
- `@Entity(tableName = "snake_case")` on data classes
- Multi-word column names use `@ColumnInfo(name = "snake_case")` — e.g., `@ColumnInfo(name = "host_key_algo")`
- Single-word fields use column name matching field name
- `@PrimaryKey(autoGenerate = true) val id: Long = 0`
- Default value `0L` for IDs means "not yet persisted"
- `defaultValue` specified on `@ColumnInfo` for schema migration safety
<!-- GSD:conventions-end -->

<!-- GSD:architecture-start source:ARCHITECTURE.md -->
## Architecture

## Pattern Overview
- Single-Activity app (`MainActivity`) hosting a Compose NavHost
- Background `TerminalManager` Android Service persists terminal connections independently of UI lifecycle
- `AppViewModel` acts as a top-level state machine coordinating migration, service binding, and authentication before exposing `AppUiState.Ready`
- Data layer uses Repository pattern over Room DAOs; no domain/use-case layer exists
- Dependency injection is Hilt throughout (SingletonComponent for app-scoped, HiltViewModel for ViewModels)
- Transport layer is abstraction-based: `AbsTransport` is subclassed by `SSH`, `Telnet`, and `Local`
## Layers
- Purpose: Render state and forward user events upward
- Location: `app/src/main/java/org/connectbot/ui/`
- Contains: Composable screens, per-screen ViewModels, shared components, theme, navigation graph
- Depends on: Service layer (via `LocalTerminalManager` CompositionLocal), Data repositories (injected into ViewModels), `TerminalBridge`
- Used by: Nothing (top of UI stack)
- Purpose: Manage live terminal connections independent of UI lifecycle
- Location: `app/src/main/java/org/connectbot/service/`
- Contains: `TerminalManager` (Android Service), `TerminalBridge` (per-connection bridge), `TerminalKeyListener`, `PromptManager`, `ConnectionNotifier`, `Relay`, `BackupAgent`
- Depends on: Transport layer, Data repositories (injected via Hilt)
- Used by: `MainActivity` (binds to service), ViewModels (receive `TerminalManager` via `AppViewModel`/`LocalTerminalManager`)
- Purpose: Protocol-specific connection implementations
- Location: `app/src/main/java/org/connectbot/transport/`
- Contains: `AbsTransport` (abstract base), `SSH`, `Telnet`, `Local`, `StreamSocket`, `TransportFactory`, `Transport` (sealed enum-like object), `JumpHostProxyData`
- Depends on: `org.connectbot:sshlib` (external SSH library), `org.connectbot:termlib` (external terminal emulator library via `org.connectbot.terminal.*` package from the library)
- Used by: `TerminalBridge`, `TerminalManager`
- Purpose: Persistent storage and repository abstraction
- Location: `app/src/main/java/org/connectbot/data/`
- Contains: `ConnectBotDatabase` (Room), DAOs (`HostDao`, `PubkeyDao`, `PortForwardDao`, `KnownHostDao`, `ColorSchemeDao`, `ProfileDao`), Repositories (`HostRepository`, `PubkeyRepository`, `ProfileRepository`, `ColorSchemeRepository`, `LogRepository`), entities, migration subsystem
- Depends on: Room, legacy migration readers
- Used by: Service layer, UI ViewModels
- Purpose: Hilt module definitions wiring the above layers
- Location: `app/src/main/java/org/connectbot/di/`
- Contains: `AppModule`, `DatabaseModule`, `DispatcherModule`, `LoggingModule`, `MigrationModule`
- Purpose: Cross-cutting helpers with no layer-specific ownership
- Location: `app/src/main/java/org/connectbot/util/`
- Contains: `PubkeyUtils`, `SecurePasswordStorage`, `BiometricKeyManager`, `Encryptor`, `PreferenceConstants`, `TerminalFont*`, `ThemeMode`, `ShortcutIconGenerator`, `ProviderLoader`, etc.
- `app/src/main/java/com/google/ase/` — Native process exec (JNI wrapper for Local transport)
- `app/src/main/java/de/mud/telnet/` — Telnet protocol handler
- `app/src/main/java/org/apache/harmony/niochar/` — Additional charset support
- `app/src/main/cpp/` — JNI C++ for ASE exec (`com_google_ase_Exec.cpp`)
## Data Flow
- App-level: `AppViewModel._uiState: StateFlow<AppUiState>` — sealed class covering `Loading`, `MigrationInProgress`, `MigrationFailed`, `Ready`
- Per-screen: each screen has a dedicated `*ViewModel` with `*UiState` data class exposed as `StateFlow`
- Service state: `TerminalManager.bridgesFlow: StateFlow<List<TerminalBridge>>` and `disconnectedFlow: StateFlow<List<Host>>`
- `TerminalManager` is passed to Compose tree via `LocalTerminalManager` CompositionLocal (set in `ConnectBotApp` when state is `Ready`)
## Key Abstractions
- Purpose: Protocol-agnostic terminal transport interface
- Examples: `app/src/main/java/org/connectbot/transport/SSH.kt`, `Telnet.kt`, `Local.kt`
- Pattern: Abstract class with `connect()`, `read()`, `write()`, `disconnect()`, `getSelectionArgs()` — subclassed per protocol
- Purpose: Bridges a live transport connection to the UI terminal canvas; manages the per-session coroutine scope
- Examples: `app/src/main/java/org/connectbot/service/TerminalBridge.kt`
- Pattern: Holds `AbsTransport` reference; exposes `StateFlow`s consumed by `ConsoleScreen`
- Purpose: Top-level app state machine ensuring UI never renders in an inconsistent state
- Examples: `app/src/main/java/org/connectbot/ui/AppViewModel.kt`
- Pattern: `Loading → (MigrationInProgress | MigrationFailed) → Ready(terminalManager)`
- Purpose: Single source of truth for each data domain; hide Room DAO details
- Examples: `app/src/main/java/org/connectbot/data/HostRepository.kt`, `PubkeyRepository.kt`, `ColorSchemeRepository.kt`, `ProfileRepository.kt`
- Pattern: `@Singleton` injected class wrapping one or more DAOs, exposing `Flow<T>` for reactive reads and `suspend fun` for writes
## Entry Points
- Location: `app/src/main/java/org/connectbot/ConnectBotApplication.kt`
- Triggers: Android system process creation
- Responsibilities: `@HiltAndroidApp` entrypoint; initializes Timber logging
- Location: `app/src/main/java/org/connectbot/ui/MainActivity.kt`
- Triggers: App launch, intent delivery (URI connections, shortcut creation, disconnect action)
- Responsibilities: Binds to `TerminalManager` service, sets Compose content, manages Android permission lifecycle, routes deep-link URIs to open connections, creates home screen shortcuts
- Location: `app/src/main/java/org/connectbot/service/TerminalManager.kt`
- Triggers: `bindService()` from `MainActivity`; persists when activity is destroyed if connections are active
- Responsibilities: Lifecycle-independent SSH/Telnet connection management, bridge lifecycle, disconnect notifications
- Location: `app/src/main/java/org/connectbot/ui/navigation/NavGraph.kt`
- Triggers: Composable runtime
- Responsibilities: Declares all routes and wires screen composables to nav callbacks; start destination is `HOST_LIST`
## Error Handling
- `MigrationResult.Success` / `MigrationResult.Failure` returned from `DatabaseMigrator.migrate()`
- `AppUiState.MigrationFailed(error, debugLog)` surfaces migration errors to UI with retry action
- ViewModels expose `error: String?` in UiState data classes; screens show error UI when non-null
- `TerminalManager` exposes a `ServiceError` shared flow for runtime service-layer errors propagated to UI
- Transport errors surface via `TerminalBridge` state flows to `ConsoleViewModel`
## Cross-Cutting Concerns
<!-- GSD:architecture-end -->

<!-- GSD:skills-start source:skills/ -->
## Project Skills

No project skills found. Add skills to any of: `.claude/skills/`, `.agents/skills/`, `.cursor/skills/`, or `.github/skills/` with a `SKILL.md` index file.
<!-- GSD:skills-end -->

<!-- GSD:workflow-start source:GSD defaults -->
## GSD Workflow Enforcement

Before using Edit, Write, or other file-changing tools, start work through a GSD command so planning artifacts and execution context stay in sync.

Use these entry points:
- `/gsd-quick` for small fixes, doc updates, and ad-hoc tasks
- `/gsd-debug` for investigation and bug fixing
- `/gsd-execute-phase` for planned phase work

Do not make direct repo edits outside a GSD workflow unless the user explicitly asks to bypass it.
<!-- GSD:workflow-end -->



<!-- GSD:profile-start -->
## Developer Profile

> Profile not yet configured. Run `/gsd-profile-user` to generate your developer profile.
> This section is managed by `generate-claude-profile` -- do not edit manually.
<!-- GSD:profile-end -->
