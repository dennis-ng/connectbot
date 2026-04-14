# Testing Patterns

**Analysis Date:** 2026-04-15

## Test Framework

**Runner (Unit):**
- JUnit 4 — `org.junit.Test`, `@Before`, `@After`
- Robolectric for Android-dependent unit tests (no device/emulator required)
- Config: inline via `@RunWith(RobolectricTestRunner::class)` or `@RunWith(AndroidJUnit4::class)`

**Runner (Instrumented/Android):**
- AndroidJUnit4 with Hilt support
- Custom `HiltTestRunner` (`app/src/androidTest/java/org/connectbot/HiltTestRunner.kt`) replaces default runner — configured as `testInstrumentationRunner` in `build.gradle.kts`
- Android Test Orchestrator enabled with `clearPackageData = true` between tests

**Assertion Libraries:**
- JUnit `Assert.*` — for ViewModel unit tests
- AssertJ (`org.assertj.core.api.Assertions.assertThat`) — for DAO and migration tests

**Mocking:**
- Mockito Kotlin (`org.mockito.kotlin.*`) — `mock()`, `whenever()`, `verify()`, `any()`, `argumentCaptor()`

**Coroutines Testing:**
- `kotlinx-coroutines-test` — `runTest`, `advanceUntilIdle`, `UnconfinedTestDispatcher`, `StandardTestDispatcher`

**UI Testing:**
- Compose Test Rule: `createAndroidComposeRule<HiltComponentActivity>()`
- `onNodeWithText`, `onNodeWithContentDescription`, `performClick`, `assertIsDisplayed`
- No Espresso-only UI tests — Compose testing API used throughout

**Run Commands:**
```bash
./gradlew test                          # Unit tests (JVM)
./gradlew connectedAndroidTest          # Instrumented tests on device/emulator
./gradlew googleDebugCoverageReport     # Generate coverage report
```

Coverage report output: `build/reports/coverage/google/debug/report.xml`

## Test File Organization

**Location:**
- Unit tests: `app/src/test/java/org/connectbot/` (mirrors main source package structure)
- Instrumented tests: `app/src/androidTest/java/org/connectbot/`

**Naming:**
- `{ClassName}Test.kt` — matches the class under test exactly
- Examples: `HostListViewModelTest.kt`, `HostDaoTest.kt`, `LegacyDatabaseMigrationIntegrationTest.kt`

**Structure:**
```
app/src/test/java/org/connectbot/
├── data/
│   ├── dao/          # DAO tests (Robolectric/AndroidJUnit4 with Room in-memory)
│   ├── entity/       # Entity unit tests
│   └── migration/    # Migration preservation tests
├── service/          # BackupFilter, etc.
└── ui/
    ├── screens/      # ViewModel tests per screen
    │   ├── hostlist/
    │   ├── console/
    │   ├── pubkeylist/
    │   ├── settings/
    │   ├── colors/
    │   └── portforwardlist/
    ├── components/   # Pure logic tests for UI utilities
    └── AppViewModelThemeTest.kt

app/src/androidTest/java/org/connectbot/
├── data/
│   └── migration/   # Full integration migration tests (require device)
├── di/              # TestDatabaseModule, etc.
├── util/            # Test utilities
├── HiltTestRunner.kt
├── MainActivityTest.kt
├── HostListScreenTest.kt
└── HostEditorScreenTest.kt
```

## Test Structure

**Suite Organization:**
```kotlin
@OptIn(ExperimentalCoroutinesApi::class)
class HostListViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var repository: HostRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        repository = mock()
        whenever(repository.observeHosts()).thenReturn(MutableStateFlow(emptyList()))
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun init_loadsSortOrderFromPreferences_whenSortedByColorTrue() = runTest {
        val viewModel = createViewModel(sortedByColor = true)
        advanceUntilIdle()

        assertTrue("sortedByColor should be true from preferences", viewModel.uiState.value.sortedByColor)
        verify(sharedPreferences).getBoolean(PreferenceConstants.SORT_BY_COLOR, false)
    }
}
```

**Patterns:**
- `@Before fun setUp()` — creates mocks and sets `Dispatchers.Main` to test dispatcher
- `@After fun tearDown()` — always calls `Dispatchers.resetMain()`
- Private factory helpers (`createViewModel(...)`) parameterize construction for different scenarios
- Each test has a KDoc comment describing Scenario + Expected behaviour

## Mocking

**Framework:** mockito-kotlin

**Patterns:**
```kotlin
// Create a mock
val repository: HostRepository = mock()

// Stub a return
val hostsFlow = MutableStateFlow(emptyList<Host>())
whenever(repository.observeHosts()).thenReturn(hostsFlow)

// Stub with argument matchers
whenever(sharedPreferences.getBoolean(PreferenceConstants.SORT_BY_COLOR, false))
    .thenReturn(true)

// Verify interaction
verify(editor).putBoolean(PreferenceConstants.SORT_BY_COLOR, true)
verify(editor).apply()

// Argument captor
val listenerCaptor = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()
verify(prefs).registerOnSharedPreferenceChangeListener(listenerCaptor.capture())
listenerCaptor.firstValue.onSharedPreferenceChanged(prefs, PreferenceConstants.THEME_MODE)
```

**What to Mock:**
- Repositories (`HostRepository`, `PubkeyRepository`, `ProfileRepository`)
- `SharedPreferences` and `SharedPreferences.Editor`
- `Context` (when not using Robolectric/ApplicationProvider)
- `TerminalManager`, `TerminalBridge` (service layer)
- `SavedStateHandle`

**What NOT to Mock:**
- Room DAOs — use real in-memory Room databases for DAO tests
- Entity data classes — use real instances (factory helpers)
- `CoroutineDispatchers` — inject a real `CoroutineDispatchers(testDispatcher, testDispatcher, testDispatcher)`

## Coroutine Dispatcher Injection

All ViewModels and Repositories accept `CoroutineDispatchers` (`app/src/main/java/org/connectbot/di/DispatcherModule.kt`). In tests, replace with all dispatchers pointing to the test dispatcher:

```kotlin
private val testDispatcher = UnconfinedTestDispatcher()  // or StandardTestDispatcher()
private val dispatchers = CoroutineDispatchers(
    default = testDispatcher,
    io = testDispatcher,
    main = testDispatcher
)
```

Use `UnconfinedTestDispatcher` when you don't need precise control over execution order. Use `StandardTestDispatcher` when testing sequenced async state changes requiring `advanceUntilIdle()`.

## Fixtures and Factories

**Test Data:**
```kotlin
// Private factory helper — named parameters with sensible defaults
private fun createTestHost(
    nickname: String,
    protocol: String = "ssh",
    hostname: String = "example.com",
    port: Int = 22,
    color: String? = "gray",
    // ...other fields with defaults
): Host = Host(nickname = nickname, protocol = protocol, ...)
```

**Location:**
- Defined as `private fun` at the bottom of the test class that needs them
- No shared fixture files — each test class owns its own factory helpers
- `TestUriBuilder.kt` (`app/src/androidTest/java/org/connectbot/util/TestUriBuilder.kt`) — shared URI construction utility for androidTest
- `TestExtensions.kt` (`app/src/androidTest/java/org/connectbot/util/TestExtensions.kt`) — shared extension functions for androidTest

## Hilt in Instrumented Tests

**Setup:**
```kotlin
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class LegacyDatabaseMigrationIntegrationTest {

    @get:Rule
    var hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var database: ConnectBotDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
    }
}
```

**Test Module Override:**
- `TestDatabaseModule` (`app/src/androidTest/java/org/connectbot/di/TestDatabaseModule.kt`) replaces `DatabaseModule` using `@TestInstallIn`
- Uses a persistent named test database (`connectbot_test.db`) with `allowMainThreadQueries()`
- DAO providers are re-exposed from the test database

**Compose UI Tests:**
```kotlin
@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class HostListScreenTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeTestRule = createAndroidComposeRule<HiltComponentActivity>()

    @Before
    fun setUp() {
        hiltRule.inject()
    }

    @Test
    fun hostListScreen_displaysTitle() {
        composeTestRule.setContent {
            ConnectBotTheme {
                HostListScreen(onNavigateToConsole = {}, ...)
            }
        }
        composeTestRule.onNodeWithText("ConnectBot").assertIsDisplayed()
    }
}
```

## DAO Tests (Room In-Memory)

DAO tests run with `@RunWith(AndroidJUnit4::class)` (requires Robolectric or device), using an in-memory Room database:

```kotlin
@RunWith(AndroidJUnit4::class)
class HostDaoTest {

    private lateinit var database: ConnectBotDatabase
    private lateinit var hostDao: HostDao

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, ConnectBotDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        hostDao = database.hostDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun insertAndRetrieveHost() = runTest {
        val host = createTestHost(nickname = "test-server")
        val id = hostDao.insert(host)

        val retrieved = hostDao.getById(id)
        assertThat(retrieved?.nickname).isEqualTo("test-server")
    }
}
```

Note: DAO tests live in `app/src/test/` (unit test source set) but use `@RunWith(AndroidJUnit4::class)` — they are Robolectric-based, not instrumented.

## Coverage

**Requirements:** No enforced minimum coverage threshold. Coverage is reported but not gated.

**Plugin:** `jacoco-android` + `coveralls`

**Report Location:** `build/reports/coverage/google/debug/report.xml`

**View Coverage:**
```bash
./gradlew googleDebugCoverageReport
# Open: app/build/reports/coverage/google/debug/index.html
```

## Test Types

**Unit Tests (`app/src/test/`):**
- ViewModel logic — state transitions, preference persistence, error handling
- DAO operations — CRUD, Flow emissions, sorting, constraints
- Entity logic — computed properties, factory helpers
- Pure utility functions — parsing, formatting
- Migration preservation — verifying legacy DB file handling

**Instrumented/Integration Tests (`app/src/androidTest/`):**
- Screen-level Compose UI tests — UI element presence, interaction, navigation callbacks
- Full migration integration — copying legacy `hosts` and `pubkeys` SQLite DBs into Room
- Profile conflict migration

**E2E Tests:** Not present. The `MainActivityTest.kt` exercises the Activity launch but is not a full user flow test.

## Common Patterns

**Async Testing:**
```kotlin
@Test
fun toggleSortOrder_persistsPreference_whenTogglingToTrue() = runTest {
    val viewModel = createViewModel(sortedByColor = false)
    advanceUntilIdle()

    viewModel.toggleSortOrder()
    advanceUntilIdle()

    assertTrue(viewModel.uiState.value.sortedByColor)
    verify(editor).putBoolean(PreferenceConstants.SORT_BY_COLOR, true)
}
```

**Flow Testing:**
```kotlin
// Emit from MutableStateFlow to simulate repository updates
hostsFlow.emit(listOf(host1, host2))
advanceUntilIdle()
```

**Error Testing:**
```kotlin
// Test that exceptions reach the UiState error field
whenever(repository.deleteHost(any())).thenThrow(RuntimeException("DB error"))
viewModel.deleteHost(host)
advanceUntilIdle()

assertEquals("DB error", viewModel.uiState.value.error)
```

**SharedPreferences Listener Testing (via argumentCaptor):**
```kotlin
val listenerCaptor = argumentCaptor<SharedPreferences.OnSharedPreferenceChangeListener>()
verify(prefs).registerOnSharedPreferenceChangeListener(listenerCaptor.capture())

// Simulate preference change
listenerCaptor.firstValue.onSharedPreferenceChanged(prefs, PreferenceConstants.THEME_MODE)
assertEquals(ThemeMode.LIGHT, viewModel.themeMode.value)
```

---

*Testing analysis: 2026-04-15*
