# Coding Conventions

**Analysis Date:** 2026-04-15

## Naming Patterns

**Files:**
- Screen composables: `PascalCase` with `Screen` suffix — `HostListScreen.kt`, `PubkeyEditorScreen.kt`
- ViewModels: `PascalCase` with `ViewModel` suffix — `HostListViewModel.kt`, `PaletteEditorViewModel.kt`
- Entities: `PascalCase` plain noun — `Host.kt`, `Pubkey.kt`, `ColorScheme.kt`
- DAOs: `PascalCase` with `Dao` suffix — `HostDao.kt`, `PortForwardDao.kt`
- Repositories: `PascalCase` with `Repository` suffix — `HostRepository.kt`, `ColorSchemeRepository.kt`
- DI modules: `PascalCase` with `Module` suffix — `AppModule.kt`, `DatabaseModule.kt`
- Dialogs: `PascalCase` with `Dialog` suffix — `ColorPickerDialog.kt`, `PortForwardEditorDialog.kt`

**Functions:**
- camelCase throughout
- Composable functions: PascalCase (exempted from ktlint `function-naming` by `ktlint_function_naming_ignore_when_annotated_with = Composable`)
- Private backing flow names: `_camelCase` prefix for `MutableStateFlow` — `_uiState`, `_errorState`

**Variables:**
- camelCase for local variables and properties
- `SCREAMING_SNAKE_CASE` for top-level constants and `companion object` constants
- Property naming rules are disabled for backing property convention (`_uiState` / `uiState` pairs)

**Types:**
- Data classes for UI state: `HostListUiState`, `ImportResult`, `ExportResult`
- Sealed classes for domain events/errors: `ServiceError` with `data class` subclasses
- Enums: PascalCase class, SCREAMING_SNAKE_CASE values — `ConnectionState.CONNECTED`, `ExportFormat.OPENSSH`

## Code Style

**Formatting:**
- Spotless plugin with ktlint 1.8.0 enforced via `./gradlew spotlessApply`
- Code style: `android_studio` (`ij_kotlin_imports_layout` applied)
- Max line length: disabled (no hard limit enforced)
- KDoc linting disabled (`ktlint_standard_kdoc = disabled`)
- Compose-specific rules via `io.nlopez.compose.rules:ktlint:0.5.7`

**Linting:**
- Error Prone (Java) via `net.ltgt.gradle.errorprone` plugin
- Kotlin: ktlint via Spotless (no separate detekt)
- Spotless ratchets from `origin/main` — only changed files are enforced in CI

**Java formatting:**
- Google Java Format applied to `app/src/main/java/org/connectbot/**/*.java`

## Import Organization

**Order (ktlint `ij_kotlin_imports_layout`):**
1. All other imports (`*`)
2. `java.**`
3. `javax.**`
4. `kotlin.**`
5. Static imports (`^`)

Example from `PubkeyListViewModel.kt`:
```kotlin
import android.content.ClipData
import androidx.lifecycle.ViewModel
import com.trilead.ssh2.crypto.Base64
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.connectbot.data.PubkeyRepository
import timber.log.Timber
import java.io.BufferedReader
import javax.inject.Inject
```

**No barrel files** — each class is imported individually from its package.

## License Headers

Every Kotlin source file begins with the Apache 2.0 license header block. This is a required pattern for all files in `app/src/`.

```kotlin
/*
 * ConnectBot: simple, powerful, open-source SSH client for Android
 * Copyright 2025 Kenny Root
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * ...
 */
```

## ViewModel Pattern

All ViewModels follow a consistent structure:
1. Private `MutableStateFlow` backing property prefixed with `_`
2. Public `StateFlow` exposed via `.asStateFlow()`
3. UI state bundled in a single `data class` (`XxxUiState`)
4. Operations launch coroutines with `viewModelScope.launch`
5. Errors caught generically with `catch (e: Exception)` and pushed to `uiState.error`

```kotlin
private val _uiState = MutableStateFlow(HostListUiState(isLoading = true))
val uiState: StateFlow<HostListUiState> = _uiState.asStateFlow()

fun deleteHost(host: Host) {
    viewModelScope.launch {
        try {
            repository.deleteHost(host)
        } catch (e: Exception) {
            _uiState.update { it.copy(error = e.message ?: "Failed to delete host") }
        }
    }
}
```

## Error Handling

**Strategy:** Errors are surfaced to the UI as strings in `uiState.error: String?`

**Patterns:**
- ViewModels catch `Exception` broadly and set `error` in UiState via `_uiState.update { it.copy(error = ...) }`
- Service-layer errors use the `ServiceError` sealed class (`app/src/main/java/org/connectbot/service/ServiceError.kt`) and propagate via `SharedFlow`
- `clearError()` function on ViewModels resets the error state to null
- Repositories use `withContext(dispatchers.io)` for all DB operations; exceptions propagate to caller

**ServiceError sealed hierarchy** (`service/ServiceError.kt`):
```kotlin
sealed class ServiceError {
    data class KeyLoadFailed(val keyName: String, val reason: String) : ServiceError()
    data class ConnectionFailed(val hostNickname: String, val hostname: String, val reason: String) : ServiceError()
    data class PortForwardLoadFailed(val hostNickname: String, val reason: String) : ServiceError()
    data class HostSaveFailed(val hostNickname: String, val reason: String) : ServiceError()
    data class ColorSchemeLoadFailed(val reason: String) : ServiceError()
}
```

## Logging

**Framework:** Timber (`import timber.log.Timber`)

**Initialization:** Injected via `TimberInitializer` (`app/src/main/java/org/connectbot/logging/TimberInitializer.kt`), planted as a Hilt-managed set of `Timber.Tree` instances in `ConnectBotApplication.onCreate()`

**Patterns:**
- `Timber.d(...)` — debug lifecycle events, connection state changes
- `Timber.e(e, ...)` — exceptions with message (`Timber.e(e, "Failed to import key")`)
- Use string templates directly: `Timber.d("onServiceConnected: manager=$manager")`
- No `Log.*` Android SDK calls; all logging goes through Timber

## Comments

**When to Comment:**
- KDoc on public repository methods and repository parameters is standard
- KDoc on private helpers is optional but common
- `// TODO:` comments are used for known gaps (primarily in `service/` layer for terminal features)
- Inline comments explain non-obvious business logic (e.g., negative ID convention for built-in color schemes)

**KDoc style** (used on repositories and complex public methods):
```kotlin
/**
 * Get the color palette for a specific scheme.
 *
 * @param schemeId The scheme ID (negative for built-in, positive for custom)
 * @return Array of 16 ARGB color values
 */
suspend fun getSchemeColors(schemeId: Long): IntArray
```

## Function Design

**Size:** Large screen composable files exist (900–1450 lines: `HostListScreen.kt`, `SettingsScreen.kt`, `SSH.kt`). No enforced function size limit but composition is preferred in Compose UI.

**Parameters:** Named arguments used consistently for data class construction and factory functions; default parameters used extensively on entity constructors and test helpers.

**Return Values:**
- `suspend fun` for async DB operations — return value directly
- Flow-returning functions named `observe*` — `observeHosts()`, `observeAllSchemes()`
- Boolean return on operations that may fail: `renameScheme(...): Boolean`
- Blocking wrappers named `*Blocking` for Java interop: `getColorsForSchemeBlocking()`

## Dependency Injection

**Framework:** Hilt (Dagger 2 under the hood)

**Patterns:**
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

---

*Convention analysis: 2026-04-15*
