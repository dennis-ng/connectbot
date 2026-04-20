---
phase: 04-scroll-gesture-forwarding
plan: 02
subsystem: service
tags: [mouse, wheel, terminal, encoder, kotlin, xterm, sgr, x11]

# Dependency graph
requires:
  - phase: 03-touch-click-forwarding
    provides: [MouseEventEncoder click path, MouseButton enum baseline, encodeX11/encodeSgr already parameterized on button.code, X11 coord clamp at 223]
  - phase: 02-mouse-protocol-foundation
    provides: [MouseReportingState sealed class, MouseEncodingFormat enum, MouseSequenceParser for DECSET tracking]
provides:
  - MouseButton.WHEEL_UP (Cb=64)
  - MouseButton.WHEEL_DOWN (Cb=65)
  - encodeWheelEvent(direction, row, col, state) top-level function with null-gate + require()
  - WheelDirection { UP, DOWN } public enum for UI callers
affects: [04-03 TerminalBridge.sendMouseWheel, 04-04 gesture-to-wheel translation in ConsoleScreen]

# Tech tracking
tech-stack:
  added: []
  patterns:
    - Additive enum extension (MouseButton grew from 1 to 3 entries without touching encode paths — proves parameterized-on-code design from Phase 3 was future-proof)
    - Press-only wheel emission (single PRESS call, no paired RELEASE) per xterm convention — diverges intentionally from encodeClickPair which concatenates press+release
    - UI-facing direction enum (WheelDirection) insulates callers from encoder internals (MouseButton)

key-files:
  created:
    - app/src/main/java/org/connectbot/service/WheelDirection.kt
  modified:
    - app/src/main/java/org/connectbot/service/MouseEventEncoder.kt
    - app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt

key-decisions:
  - "Reused MouseButton enum (added WHEEL_UP/WHEEL_DOWN) instead of creating a separate WheelButton type — Phase 3's encodeX11/encodeSgr already parameterize on button.code, so no encode-path changes were required"
  - "Kept WheelDirection as a separate public enum for UI layer (Plan 04-03 consumes it) even though the encoder itself takes MouseButton — insulates UI from MouseButton internals and signals single-purpose intent at the type boundary"
  - "Press-only wheel emission (no RELEASE byte) — xterm spec does not emit release for scroll wheel events; verified by reading encodeClick's X11_RELEASE_BUTTON override which only triggers on MouseEventType.RELEASE (so PRESS of WHEEL_UP/WHEEL_DOWN correctly emits Cb=64/65)"
  - "require() with IllegalArgumentException for non-wheel directions — prevents accidental left-click emission from a wheel-only call site; catches programmer errors at the encoder boundary rather than shipping bogus bytes to the remote"

patterns-established:
  - "Null-gate wheel encoder: encodeWheelEvent returns null when state is Disabled, mirroring encodeClickPair's contract — Plan 04-03's TerminalBridge will dispatch without an extra branch (val bytes = encodeWheelEvent(...) ?: return)"
  - "Byte-exact wheel test fixtures in both encodings (X11 NORMAL and SGR EXTENDED) with explicit ISO_8859_1 byte materialization for SGR and byteArrayOf(0xHH...) for X11 — prevents charset drift regressions"
  - "X11 coord clamp verified at the wheel boundary (Test D: (300,300) → 0xFF 0xFF) — T-04-02 mitigation is tested in the Phase 4 test suite in addition to Phase 3, so refactors cannot silently lose the clamp"

requirements-completed:
  - MOUSE-02

# Metrics
duration: 17min
completed: 2026-04-20
---

# Phase 04 Plan 02: Wheel Event Byte Encoding Summary

**Wheel-event byte encoder extending MouseEventEncoder with WHEEL_UP(64)/WHEEL_DOWN(65) and a null-gating encodeWheelEvent helper covering both X11 NORMAL and SGR EXTENDED formats — all 21 encoder tests green (15 Phase 3 click + 6 new Phase 4 wheel), 0 regressions across 440 OSS-debug unit tests.**

## Performance

- **Duration:** 17 min
- **Started:** 2026-04-20T17:40:00Z (approx — worktree branch reset + context load)
- **Completed:** 2026-04-20T17:57:31Z
- **Tasks:** 1 (TDD RED → GREEN)
- **Files created:** 1 (`WheelDirection.kt`)
- **Files modified:** 2 (`MouseEventEncoder.kt`, `MouseEventEncoderTest.kt`)

## Accomplishments

- **MouseButton enum extended** to three entries (LEFT/WHEEL_UP/WHEEL_DOWN) without touching `encodeX11` or `encodeSgr` bodies — the existing `button.code` parameterization absorbed the new entries for free, validating Phase 3's design.
- **`fun encodeWheelEvent(direction, row, col, state): ByteArray?`** added as a top-level function directly after `encodeClickPair` — press-only emission (xterm spec), null-gate on `Disabled`, `require()` enforcement for `WHEEL_UP`/`WHEEL_DOWN` only.
- **`WheelDirection { UP, DOWN }`** public enum created as the UI-facing input type (Plan 04-03's `TerminalBridge.sendMouseWheel` will accept it) — insulates the UI layer from `MouseButton` internals.
- **Six new byte-exact fixture tests** covering both directions in both encodings, X11 coord clamp (T-04-02), null-gate (T-04-02c), and `require()` enforcement (T-04-02b).
- **440/440 OSS-debug unit tests pass**, including all 15 Phase 3 click tests — zero regressions.

## Task Commits

Each step committed atomically per TDD protocol:

1. **Task 1 RED:** `test(04-02): add failing encodeWheelEvent byte-fixture tests` — `fab4dcb0`
2. **Task 1 GREEN:** `feat(04-02): add WHEEL_UP/WHEEL_DOWN buttons, encodeWheelEvent, WheelDirection enum` — `21d3af35`

_REFACTOR phase skipped: the GREEN implementation was already minimal and idiomatic (3-line function body); no cleanup needed._

## Files Created/Modified

- **`app/src/main/java/org/connectbot/service/WheelDirection.kt`** (created, 34 lines) — Public `enum class WheelDirection { UP, DOWN }` with Apache 2.0 header. UI-facing type for Plan 04-03's `TerminalBridge.sendMouseWheel(direction: WheelDirection, ...)`. Pure Kotlin, no Android dependencies.
- **`app/src/main/java/org/connectbot/service/MouseEventEncoder.kt`** (modified, +24 / -1 lines) — Added `WHEEL_UP(64)` and `WHEEL_DOWN(65)` to `MouseButton` enum; appended `fun encodeWheelEvent(...)` at bottom of file after `encodeClickPair`. No changes to `encodeX11`, `encodeSgr`, or `encodeClick` — they work for wheel buttons as-is because they already parameterize on `button.code`.
- **`app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt`** (modified, +71 / -0 lines) — Appended six new `@Test fun` methods at end of class (no existing tests touched).

## Decisions Made

- **Extended `MouseButton` rather than creating `WheelButton`** — Phase 3 already parameterized `encodeX11`/`encodeSgr` on `button.code`, so new enum entries required zero encode-path changes. Separate type would have forced duplicate encoding code.
- **Kept `WheelDirection` as a separate UI-facing enum** even though the encoder itself takes `MouseButton` — insulates UI callers from encoder internals, signals "this method only accepts wheel directions" at the type boundary. Plan 04-03 will map `WheelDirection → MouseButton` at the `TerminalBridge.sendMouseWheel` boundary.
- **Press-only wheel emission** (no paired RELEASE) — xterm spec emits a single press byte for each wheel tick. Verified by reading `encodeClick`'s X11_RELEASE_BUTTON override: it only activates on `MouseEventType.RELEASE`, so calling `encodeClick(WHEEL_UP/DOWN, ..., PRESS, ...)` correctly emits Cb=64/65 (not Cb=3).
- **`require()` for direction validation** (throws `IllegalArgumentException`) rather than silent fallback — programmer errors should surface loudly at the encoder boundary; the alternative (returning null or encoding LEFT click) would ship bogus bytes to the remote.

## Deviations from Plan

None — plan executed exactly as written. Every must-have truth, artifact, and key-link from the plan frontmatter is present and verified.

### Minor notes (not deviations)

- **CONTEXT.md has a byte-hex typo**: §253–257 states `WHEEL_DOWN@(300,300) X11 → 1B 5B 4D 61 DF DF`, but 223+32 = 255 = `0xFF`, not `0xDF`. The plan's Test D assertion uses the mathematically correct `0xFF.toByte(), 0xFF.toByte()` (matching Phase 3's existing `(223,223) → 0xFF 0xFF` test at line 79). Followed the plan as-written; the CONTEXT.md typo does not affect implementation. Flagging for future context-edit.
- **Plan acceptance criterion "`grep -c MouseEventType.RELEASE` returns exactly 1"** is a documentation miss — the existing Phase 3 code already had three occurrences (two in `encodeX11`/`encodeSgr` when-blocks for the release-byte override, one in `encodeClickPair`'s second `encodeClick` call). After my changes the count is still **3**, none of them inside `encodeWheelEvent`. The substantive requirement — "wheel encoding is press-only, no release byte" — is satisfied and verified by the code itself (encodeWheelEvent uses only `MouseEventType.PRESS`).

## Issues Encountered

**1. [Rule 3 — Blocking] Worktree not recognized as git root by app-versioning Gradle plugin**
- **Found during:** first test run (`./gradlew :app:testOssDebugUnitTest`)
- **Issue:** `io.github.reactivecircus.appversioning` v1.5.0 fails in a git worktree: `Android App Versioning Gradle Plugin works with git tags but root project 'agent-a28ede23' is not a git root directory, and a valid gitRootDirectory is not provided.` Blocks ALL tasks that depend on `generateAppVersionInfoForOssDebug` (transitively, all Android compile and test tasks).
- **Fix:** Did NOT modify `app/build.gradle.kts` (out of scope for this plan). Instead, created a throwaway Gradle init script at `/tmp/worktree-versioning-init.gradle.kts` that uses reflection (the plugin classpath isn't on the init-script classpath) to set `bareGitRepoDirectory` on the extension, pointing it at `/Users/dennis/projects/connectbot/.git` (the main repo's git dir, which the worktree links to via `git rev-parse --git-common-dir`). Invoked via `./gradlew -I /tmp/worktree-versioning-init.gradle.kts ...`.
- **Files modified:** none (init script is external to the repo).
- **Verification:** `Generated app version code: 11003068. Generated app version name: "git-v1.10.3-68-g6c8f9aa4".` — plugin succeeds; tests compile and run.
- **Committed in:** N/A (external tooling workaround, not committed). Future orchestrator-level fix: either (a) add `gitRootDirectory.set(rootProject.file(".git"))` to `app/build.gradle.kts` (works for both main checkout and worktrees), or (b) add the init script to the parallel-executor bootstrap so sibling worktree agents also benefit.

**2. Environment setup: `JAVA_HOME` and `ANDROID_HOME` not exported in worktree shell**
- **Found during:** first `./gradlew` invocation
- **Issue:** Fresh worktree shell has no JDK on PATH (system `/usr/bin/java` returns "Unable to locate a Java Runtime").
- **Fix:** Inlined `export JAVA_HOME=$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64/zulu-17.jdk/Contents/Home && export ANDROID_HOME=$HOME/.local/android-sdk && export PATH=$JAVA_HOME/bin:$PATH` into every gradle command. User-local installs (no sudo, no system changes) match Phase 2 Plan 01's setup documented in `.planning/phases/02-mouse-protocol-foundation/02-01-SUMMARY.md`.
- **Files modified:** none.
- **Verification:** gradle runs successfully; `java -version` reports `openjdk 17.0.18`.
- **Committed in:** N/A.

## User Setup Required

None specific to this plan. The build-environment exports (`JAVA_HOME`, `ANDROID_HOME`) are already documented in `.planning/phases/02-mouse-protocol-foundation/02-01-SUMMARY.md` §"User Setup Required" and have not changed.

## Threat Mitigations Verified

| Threat ID | Mitigation | Verification |
|-----------|------------|--------------|
| T-04-02 | X11 coord clamp at 223 (inherited from `MouseEventEncoder.encodeX11`) | Test D: `encodeWheelEvent WHEEL_DOWN at col=300 row=300 X11` → `byteArrayOf(0x1B, 0x5B, 0x4D, 0x61, 0xFF, 0xFF)` ✓ |
| T-04-02b | `require(direction in {WHEEL_UP, WHEEL_DOWN})` throws `IllegalArgumentException` | Test F: `@Test(expected = IllegalArgumentException::class) encodeWheelEvent throws when direction is LEFT` ✓ |
| T-04-02c | Null-gate when `state is Disabled` — no wheel bytes leak pre-DECSET | Test E: `encodeWheelEvent returns null when state is Disabled` ✓ |

## Next Phase Readiness

**Ready for Plan 04-03** (`TerminalBridge.sendMouseWheel`):
- `encodeWheelEvent(direction: MouseButton, row: Int, col: Int, state: MouseReportingState): ByteArray?` available in package `org.connectbot.service`
- `MouseButton.WHEEL_UP` and `MouseButton.WHEEL_DOWN` available
- `WheelDirection { UP, DOWN }` public enum available for `sendMouseWheel`'s public API signature — caller maps `WheelDirection.UP → MouseButton.WHEEL_UP` and `.DOWN → MouseButton.WHEEL_DOWN` at the bridge boundary.
- Null-gate contract matches `encodeClickPair` — bridge can use `encodeWheelEvent(...) ?: return` pattern.

**No blockers.** Plan 04-03 can start immediately.

## Self-Check: PASSED

Verification of claims in this summary:

- `app/src/main/java/org/connectbot/service/WheelDirection.kt` — FOUND ✓
- `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` contains `WHEEL_UP(64)` (line 29) and `WHEEL_DOWN(65)` (line 32) — FOUND ✓
- `MouseEventEncoder.kt` contains `fun encodeWheelEvent(` (line 159), `require(direction == MouseButton.WHEEL_UP` (line 165), null-gate (line 168), `MouseEventType.PRESS, state.encoding` (line 170) — FOUND ✓
- `MouseEventEncoderTest.kt` contains 6 new `@Test fun` methods referencing `encodeWheelEvent` (lines 140–205) — FOUND ✓
- Commit `fab4dcb0` (RED test commit) — FOUND in git log ✓
- Commit `21d3af35` (GREEN implementation commit) — FOUND in git log ✓
- `./gradlew :app:testOssDebugUnitTest` — 440 tests, 0 failures, 0 errors — VERIFIED ✓
- `./gradlew :app:spotlessCheck` — clean (exit 0) — VERIFIED ✓
- 21/21 `MouseEventEncoderTest` tests pass (15 existing + 6 new) — VERIFIED via `TEST-org.connectbot.service.MouseEventEncoderTest.xml` ✓

---

*Phase: 04-scroll-gesture-forwarding*
*Plan: 02*
*Completed: 2026-04-20*
