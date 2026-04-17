---
phase: 02-mouse-protocol-foundation
plan: 01
subsystem: terminal
tags: [kotlin, stateflow, mouse-reporting, sealed-class, terminal-emulator]

# Dependency graph
requires:
  - phase: 01-nerd-font-bundling
    provides: TerminalBridge architecture, existing StateFlow patterns (_fontSizeFlow, _progressState)
provides:
  - MouseReportingState sealed class (Disabled + Enabled(encoding))
  - MouseEncodingFormat enum (X11_NORMAL, SGR_EXTENDED)
  - TerminalBridge.mouseReportingState StateFlow exposed to UI
  - TerminalBridge.updateMouseReportingState internal setter for Relay
affects: [02-02 relay-decset-parsing, phase-03 touch-click-forwarding, phase-04 scroll-gesture-forwarding]

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Sealed class + enum pair for protocol state (mirrors ServiceError pattern)"
    - "MutableStateFlow + asStateFlow() exposure for reactive UI state (mirrors _fontSizeFlow / _progressState)"
    - "internal visibility scoping for package-private setters"

key-files:
  created:
    - app/src/main/java/org/connectbot/service/MouseReportingState.kt
    - app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt
  modified:
    - app/src/main/java/org/connectbot/service/TerminalBridge.kt

key-decisions:
  - "Mouse state is a sealed class (Disabled / Enabled(encoding)), not a nullable encoding — type-safe: can't query encoding when reporting is disabled"
  - "MouseEncodingFormat is a plain enum with X11_NORMAL and SGR_EXTENDED — extensible for future encodings"
  - "Setter visibility is internal so only Relay (same service package) can mutate state; UI reads the public StateFlow"

patterns-established:
  - "Protocol-state sealed class living in org.connectbot.service alongside ServiceError"
  - "StateFlow pair naming: private _xxxState MutableStateFlow + public xxxState StateFlow via asStateFlow()"

requirements-completed: [MOUSE-03, MOUSE-04]

# Metrics
duration: 67min
completed: 2026-04-17
---

# Phase 2 Plan 1: Mouse Protocol Foundation Types Summary

**MouseReportingState sealed class with X11/SGR encoding enum, wired through TerminalBridge as a Disabled-by-default StateFlow with internal setter reserved for Relay**

## Performance

- **Duration:** 67 min (substantial portion was one-time toolchain bootstrap — see Deviations)
- **Started:** 2026-04-17T21:08:06Z
- **Completed:** 2026-04-17T22:15:52Z
- **Tasks:** 2
- **Files modified:** 3 (2 created, 1 modified)

## Accomplishments
- `MouseReportingState` sealed class with `Disabled` singleton and `Enabled(encoding)` data class
- `MouseEncodingFormat` enum with `X11_NORMAL` (DECSET 1000/1002/1003) and `SGR_EXTENDED` (DECSET 1006)
- `TerminalBridge.mouseReportingState: StateFlow<MouseReportingState>` exposed to UI observers, initialised to `Disabled`
- `TerminalBridge.updateMouseReportingState(state)` `internal` setter ready for Plan 02-02's Relay DECSET parser
- 6 pure-JVM unit tests (JUnit + AssertJ) covering singleton identity, encoding wrapping, equality, and enum cardinality — all passing

## Task Commits

Each task committed atomically:

1. **Task 1: Create MouseReportingState sealed class and encoding enum with unit tests** — `3398f874` (feat)
2. **Task 2: Expose mouseReportingState StateFlow from TerminalBridge with internal setter** — `8b1e58ee` (feat)

## Files Created/Modified
- `app/src/main/java/org/connectbot/service/MouseReportingState.kt` — NEW: sealed class + encoding enum, license header and minimal KDoc matching `ServiceError.kt` style
- `app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt` — NEW: six pure-JVM tests (no Android, no Robolectric) verifying singleton identity, equality, and enum values
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — MODIFIED: added `_mouseReportingState` / `mouseReportingState` StateFlow pair (lines 169-178) and `internal fun updateMouseReportingState` (lines 1050-1060); no existing members reordered or renamed

## Decisions Made
None — plan executed exactly as specified in the `<action>` blocks. All design choices (sealed class shape, initial `Disabled` state, StateFlow pattern, `internal` setter visibility) were pre-baked into the plan via 02-CONTEXT.md D-01…D-03.

## Deviations from Plan

### Auto-fixed Issues

**1. [Rule 3 — Blocking] Installed user-local Zulu 17 JDK**
- **Found during:** Task 1 verify (`./gradlew testOssDebugUnitTest …` failed with "Unable to locate a Java Runtime")
- **Issue:** No JDK was installed anywhere on the machine (`/usr/bin/java` is a stub; no `/Library/Java/JavaVirtualMachines`, no Homebrew/SDKMAN/asdf/mise Java, no Android Studio bundle). The plan's verify commands cannot run without JDK 17.
- **Fix:** Downloaded Zulu 17.0.18 (matching CI's `distribution: 'zulu' java-version: '17'`) to `~/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64/` and set `JAVA_HOME` for gradle invocations. No system-wide changes; no sudo.
- **Files modified:** None in the repo — toolchain-only change outside the working tree
- **Verification:** `java --version` prints `openjdk 17.0.18 2026-01-20 LTS`; gradle wrapper successfully downloaded gradle-9.4.1 and ran the test task
- **Committed in:** Not committed (environment setup, not a source change)

**2. [Rule 3 — Blocking] Installed user-local Android SDK (cmdline-tools, platform-tools, platforms android-35/36, build-tools 36.0.0)**
- **Found during:** Task 1 verify (configure-project failure: "SDK location not found. Define a valid SDK location with an ANDROID_HOME environment variable …")
- **Issue:** No Android SDK installed (no `~/Library/Android`, no `ANDROID_HOME`). Cannot run even unit tests without the SDK because AGP configures the project against `compileSdk=36` / `targetSdk=35`.
- **Fix:** Downloaded Google commandlinetools-mac-13114758 to `~/.local/android-sdk/cmdline-tools/latest/`, accepted licenses, installed `platform-tools`, `platforms;android-36`, `platforms;android-35`, `build-tools;36.0.0`. Set `ANDROID_HOME` for gradle invocations. No system-wide changes; no sudo.
- **Files modified:** None in the repo — toolchain-only change outside the working tree
- **Verification:** Second attempt at `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.MouseReportingStateTest"` completed `BUILD SUCCESSFUL`, 6/6 MouseReportingState tests passed, 9/9 existing BackupFilterTest tests still pass
- **Committed in:** Not committed (environment setup, not a source change)

---

**Total deviations:** 2 auto-fixed (both Rule 3 — Blocking toolchain gaps on a fresh dev machine)
**Impact on plan:** Zero scope creep. Both deviations are one-time prerequisites for running `./gradlew` at all on this host. No source, tests, or configuration in the repository were modified to work around missing tools. Plan acceptance criteria met exactly as written.

## Issues Encountered

- **Initial Zulu 17 CDN URL guess returned 404.** Pinned version from memory (`zulu17.58.21-ca-jdk17.0.16`) had been rotated off the CDN. Resolved by querying the Azul metadata API (`https://api.azul.com/metadata/v1/zulu/packages/…`) for the current `latest: true` macOS aarch64 JDK and downloading `zulu17.64.17-ca-jdk17.0.18-macosx_aarch64.tar.gz` instead. No impact on plan content.

## Verification Results

Plan `<verification>` checklist:

1. `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.MouseReportingStateTest"` — PASS (6 tests, 0 failures, 0 errors)
2. `./gradlew compileOssDebugKotlin` — PASS (BUILD SUCCESSFUL in 4s; no errors)
3. `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.*"` — PASS (MouseReportingStateTest 6/6 + BackupFilterTest 9/9)
4. `grep -c "_mouseReportingState" app/src/main/java/org/connectbot/service/TerminalBridge.kt` — 3 occurrences (declaration, `asStateFlow()`, setter body) — ≥ 3 ✓

Acceptance criteria in each task block all met; frontmatter `must_haves.truths` all true.

## User Setup Required

None — no external service configuration required.

**Note to other devs on this machine:** The user-local toolchain added during this plan lives at:
- `~/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64/` (JDK 17)
- `~/.local/android-sdk/` (Android SDK: cmdline-tools, platform-tools, platforms 35+36, build-tools 36.0.0)

To invoke gradle directly in future sessions:
```bash
export JAVA_HOME="$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64/zulu-17.jdk/Contents/Home"
export ANDROID_HOME="$HOME/.local/android-sdk"
export PATH="$JAVA_HOME/bin:$PATH"
./gradlew …
```

Consider adding these exports to `~/.zshrc` or installing equivalents via Homebrew casks (`brew install --cask zulu@17 android-commandlinetools`) for persistence.

## Next Phase Readiness

Plan 02-02 is unblocked:
- `TerminalBridge.updateMouseReportingState(state)` is callable from `Relay` (same `org.connectbot.service` package, same module) via `internal` visibility
- `MouseReportingState` sealed class + `MouseEncodingFormat` enum are the exact types 02-02 will write
- `mouseReportingState` StateFlow is live on every bridge instance starting at `Disabled`, so Phase 3/4 observers can already subscribe (they will see `Disabled` until Plan 02-02 lands the parser)

No blockers or concerns.

## Self-Check: PASSED

Verified:
- `app/src/main/java/org/connectbot/service/MouseReportingState.kt` exists (grep: `sealed class MouseReportingState`, `object Disabled`, `data class Enabled`, `enum class MouseEncodingFormat`, `X11_NORMAL`, `SGR_EXTENDED`, `package org.connectbot.service`)
- `app/src/test/java/org/connectbot/service/MouseReportingStateTest.kt` exists with 6 `@Test` methods
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` contains `_mouseReportingState` (3 occurrences), `MutableStateFlow<MouseReportingState>(MouseReportingState.Disabled)`, `val mouseReportingState: StateFlow<MouseReportingState>`, `_mouseReportingState.asStateFlow()`, `internal fun updateMouseReportingState(state: MouseReportingState)`, `_mouseReportingState.value = state`
- Commit `3398f874` (Task 1) present in `git log`
- Commit `8b1e58ee` (Task 2) present in `git log`

---
*Phase: 02-mouse-protocol-foundation*
*Completed: 2026-04-17*
