# Architecture

**Analysis Date:** 2026-04-15

## Pattern Overview

**Overall:** Android MVVM with a long-running background Service, Hilt DI, Jetpack Compose UI, and Room database.

**Key Characteristics:**
- Single-Activity app (`MainActivity`) hosting a Compose NavHost
- Background `TerminalManager` Android Service persists terminal connections independently of UI lifecycle
- `AppViewModel` acts as a top-level state machine coordinating migration, service binding, and authentication before exposing `AppUiState.Ready`
- Data layer uses Repository pattern over Room DAOs; no domain/use-case layer exists
- Dependency injection is Hilt throughout (SingletonComponent for app-scoped, HiltViewModel for ViewModels)
- Transport layer is abstraction-based: `AbsTransport` is subclassed by `SSH`, `Telnet`, and `Local`

## Layers

**UI Layer:**
- Purpose: Render state and forward user events upward
- Location: `app/src/main/java/org/connectbot/ui/`
- Contains: Composable screens, per-screen ViewModels, shared components, theme, navigation graph
- Depends on: Service layer (via `LocalTerminalManager` CompositionLocal), Data repositories (injected into ViewModels), `TerminalBridge`
- Used by: Nothing (top of UI stack)

**Service Layer:**
- Purpose: Manage live terminal connections independent of UI lifecycle
- Location: `app/src/main/java/org/connectbot/service/`
- Contains: `TerminalManager` (Android Service), `TerminalBridge` (per-connection bridge), `TerminalKeyListener`, `PromptManager`, `ConnectionNotifier`, `Relay`, `BackupAgent`
- Depends on: Transport layer, Data repositories (injected via Hilt)
- Used by: `MainActivity` (binds to service), ViewModels (receive `TerminalManager` via `AppViewModel`/`LocalTerminalManager`)

**Transport Layer:**
- Purpose: Protocol-specific connection implementations
- Location: `app/src/main/java/org/connectbot/transport/`
- Contains: `AbsTransport` (abstract base), `SSH`, `Telnet`, `Local`, `StreamSocket`, `TransportFactory`, `Transport` (sealed enum-like object), `JumpHostProxyData`
- Depends on: `org.connectbot:sshlib` (external SSH library), `org.connectbot:termlib` (external terminal emulator library via `org.connectbot.terminal.*` package from the library)
- Used by: `TerminalBridge`, `TerminalManager`

**Data Layer:**
- Purpose: Persistent storage and repository abstraction
- Location: `app/src/main/java/org/connectbot/data/`
- Contains: `ConnectBotDatabase` (Room), DAOs (`HostDao`, `PubkeyDao`, `PortForwardDao`, `KnownHostDao`, `ColorSchemeDao`, `ProfileDao`), Repositories (`HostRepository`, `PubkeyRepository`, `ProfileRepository`, `ColorSchemeRepository`, `LogRepository`), entities, migration subsystem
- Depends on: Room, legacy migration readers
- Used by: Service layer, UI ViewModels

**DI Layer:**
- Purpose: Hilt module definitions wiring the above layers
- Location: `app/src/main/java/org/connectbot/di/`
- Contains: `AppModule`, `DatabaseModule`, `DispatcherModule`, `LoggingModule`, `MigrationModule`

**Utility Layer:**
- Purpose: Cross-cutting helpers with no layer-specific ownership
- Location: `app/src/main/java/org/connectbot/util/`
- Contains: `PubkeyUtils`, `SecurePasswordStorage`, `BiometricKeyManager`, `Encryptor`, `PreferenceConstants`, `TerminalFont*`, `ThemeMode`, `ShortcutIconGenerator`, `ProviderLoader`, etc.

**Vendored/Embedded Libraries:**
- `app/src/main/java/com/google/ase/` — Native process exec (JNI wrapper for Local transport)
- `app/src/main/java/de/mud/telnet/` — Telnet protocol handler
- `app/src/main/java/org/apache/harmony/niochar/` — Additional charset support
- `app/src/main/cpp/` — JNI C++ for ASE exec (`com_google_ase_Exec.cpp`)

## Data Flow

**Connecting to a Host (URI intent):**

1. `MainActivity.onNewIntent()` or `onCreate()` captures `intent.data` URI
2. `AppViewModel.checkAndRequestNotificationPermission()` gates the flow (requests Android permission if needed)
3. `MainActivity.handleConnectionUri()` calls `TerminalManager.openConnection(uri)` on the service
4. `TerminalManager` resolves the host via `TransportFactory.findHost()` → `HostRepository`
5. `TerminalManager.openConnection(host)` creates a `TerminalBridge`, which creates the appropriate `AbsTransport` subclass and starts a coroutine calling `transport.connect()`
6. `TerminalBridge` is added to `_bridgesFlow` (StateFlow)
7. `ConsoleViewModel` (subscribed to `manager.bridgesFlow`) updates `ConsoleUiState`
8. Navigation: `MainActivity` calls `navController.navigate("console/${host.id}")`
9. `ConsoleScreen` renders the terminal canvas by reading from `TerminalBridge`

**Host Data CRUD:**

1. ViewModel calls `HostRepository` method (suspend fun or Flow)
2. `HostRepository` calls `HostDao` (Room)
3. Room emits updates via Flow; ViewModel collects and maps to UiState
4. Composable screen recomposes from updated UiState StateFlow

**State Management:**
- App-level: `AppViewModel._uiState: StateFlow<AppUiState>` — sealed class covering `Loading`, `MigrationInProgress`, `MigrationFailed`, `Ready`
- Per-screen: each screen has a dedicated `*ViewModel` with `*UiState` data class exposed as `StateFlow`
- Service state: `TerminalManager.bridgesFlow: StateFlow<List<TerminalBridge>>` and `disconnectedFlow: StateFlow<List<Host>>`
- `TerminalManager` is passed to Compose tree via `LocalTerminalManager` CompositionLocal (set in `ConnectBotApp` when state is `Ready`)

## Key Abstractions

**`AbsTransport`:**
- Purpose: Protocol-agnostic terminal transport interface
- Examples: `app/src/main/java/org/connectbot/transport/SSH.kt`, `Telnet.kt`, `Local.kt`
- Pattern: Abstract class with `connect()`, `read()`, `write()`, `disconnect()`, `getSelectionArgs()` — subclassed per protocol

**`TerminalBridge`:**
- Purpose: Bridges a live transport connection to the UI terminal canvas; manages the per-session coroutine scope
- Examples: `app/src/main/java/org/connectbot/service/TerminalBridge.kt`
- Pattern: Holds `AbsTransport` reference; exposes `StateFlow`s consumed by `ConsoleScreen`

**`AppUiState` (sealed class):**
- Purpose: Top-level app state machine ensuring UI never renders in an inconsistent state
- Examples: `app/src/main/java/org/connectbot/ui/AppViewModel.kt`
- Pattern: `Loading → (MigrationInProgress | MigrationFailed) → Ready(terminalManager)`

**Repositories:**
- Purpose: Single source of truth for each data domain; hide Room DAO details
- Examples: `app/src/main/java/org/connectbot/data/HostRepository.kt`, `PubkeyRepository.kt`, `ColorSchemeRepository.kt`, `ProfileRepository.kt`
- Pattern: `@Singleton` injected class wrapping one or more DAOs, exposing `Flow<T>` for reactive reads and `suspend fun` for writes

## Entry Points

**Application:**
- Location: `app/src/main/java/org/connectbot/ConnectBotApplication.kt`
- Triggers: Android system process creation
- Responsibilities: `@HiltAndroidApp` entrypoint; initializes Timber logging

**Main Activity:**
- Location: `app/src/main/java/org/connectbot/ui/MainActivity.kt`
- Triggers: App launch, intent delivery (URI connections, shortcut creation, disconnect action)
- Responsibilities: Binds to `TerminalManager` service, sets Compose content, manages Android permission lifecycle, routes deep-link URIs to open connections, creates home screen shortcuts

**TerminalManager Service:**
- Location: `app/src/main/java/org/connectbot/service/TerminalManager.kt`
- Triggers: `bindService()` from `MainActivity`; persists when activity is destroyed if connections are active
- Responsibilities: Lifecycle-independent SSH/Telnet connection management, bridge lifecycle, disconnect notifications

**Navigation Graph:**
- Location: `app/src/main/java/org/connectbot/ui/navigation/NavGraph.kt`
- Triggers: Composable runtime
- Responsibilities: Declares all routes and wires screen composables to nav callbacks; start destination is `HOST_LIST`

## Error Handling

**Strategy:** Sealed result types and StateFlow error fields; no global crash handler beyond Timber logging.

**Patterns:**
- `MigrationResult.Success` / `MigrationResult.Failure` returned from `DatabaseMigrator.migrate()`
- `AppUiState.MigrationFailed(error, debugLog)` surfaces migration errors to UI with retry action
- ViewModels expose `error: String?` in UiState data classes; screens show error UI when non-null
- `TerminalManager` exposes a `ServiceError` shared flow for runtime service-layer errors propagated to UI
- Transport errors surface via `TerminalBridge` state flows to `ConsoleViewModel`

## Cross-Cutting Concerns

**Logging:** Timber; initialized in `ConnectBotApplication` via `TimberInitializer` (from `org/connectbot/logging/`). All log calls use `Timber.d/i/e/w`.

**Validation:** Performed inside ViewModels before repository calls; no separate validation layer.

**Authentication:** Biometric/device-credential gate controlled by `AppViewModel.authOnLaunchEnabled` and `isAuthenticated` StateFlow. `AuthenticationScreen` shown before NavHost when enabled. `BiometricKeyManager` + `BiometricPromptHelper` handle keystore-backed key operations.

**Concurrency:** `CoroutineDispatchers` injectable wrapper (`di/DispatcherModule.kt`) used throughout for testability. Service and bridge use `SupervisorJob` + `Dispatchers.Default` scopes.

---

*Architecture analysis: 2026-04-15*
