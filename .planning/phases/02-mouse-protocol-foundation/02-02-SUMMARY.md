---
phase: 02-mouse-protocol-foundation
plan: 02
subsystem: terminal
tags: [kotlin, mouse-reporting, decset, decreset, csi-parser, relay]

# Dependency graph
requires:
  - phase: 02-mouse-protocol-foundation
    provides: "MouseReportingState sealed class, MouseEncodingFormat enum, TerminalBridge.mouseReportingState StateFlow, internal updateMouseReportingState setter (Plan 02-01)"
provides:
  - MouseSequenceParser class — stateful DECSET/DECRESET byte-stream parser
  - Relay pipeline wiring: parser invoked on every newly-read chunk, forwards to TerminalBridge.updateMouseReportingState
  - Cross-call state machine that resolves sequences split across read boundaries
affects: [phase-03 touch-click-forwarding, phase-04 scroll-gesture-forwarding]

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Stateful protocol-parser class living in org.connectbot.service, driven by a Phase enum"
    - "Pure-JVM parser + callback pattern: parser is independent of Android so it can be unit-tested without Robolectric"
    - "Non-mutating scan-then-forward pipeline: parser inspects bytes but emulator write path is byte-identical"

key-files:
  created:
    - app/src/main/java/org/connectbot/service/MouseSequenceParser.kt
    - app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt
  modified:
    - app/src/main/java/org/connectbot/service/Relay.kt

key-decisions:
  - "Parser is a pure-JVM class with a lambda callback, not an Android-dependent type — keeps unit tests Robolectric-free and fast"
  - "State tracked as two boolean flags (legacyActive, sgrActive) plus lastEmitted state; emission only fires on actual transitions (dedupes redundant DECSETs)"
  - "Relay integration is additive only: parser call site sits between transport.read and the existing decode/encode/writeInput pipeline — bytes to the terminal emulator are unchanged"

patterns-established:
  - "Protocol parsers in service package follow: StringBuilder paramBuffer + Phase enum state machine + parseParams helper"
  - "Relay-to-Bridge state propagation: Relay constructs the parser with a lambda that calls bridge.updateMouseReportingState"

requirements-completed: [MOUSE-03, MOUSE-04]

# Metrics
duration: 4min
completed: 2026-04-17
---

# Phase 2 Plan 2: Relay DECSET/DECRESET Parsing Summary

**Stateful CSI parser detects DECSET/DECRESET modes 1000/1002/1003/1006 in the transport byte stream and drives TerminalBridge.mouseReportingState; Relay wiring is additive so bytes to the terminal emulator are unchanged**

## Performance

- **Duration:** ~4 min (toolchain already warm from Plan 02-01)
- **Started:** 2026-04-17T22:19:42Z
- **Completed:** 2026-04-17T22:23:42Z
- **Tasks:** 2
- **Files modified:** 3 (2 created, 1 modified)

## Accomplishments
- `MouseSequenceParser` — pure-JVM class with a 5-state phase machine (`NORMAL`, `AFTER_ESC`, `AFTER_CSI`, `IN_PRIVATE`, `IN_PUBLIC`) that scans byte ranges for private-mode CSI sequences and emits `MouseReportingState` transitions via a callback
- Parser handles combined parameters (`ESC[?1000;1006h`), sequences split across `parse()` calls, interleaved output, and unrelated public/private CSIs without false positives
- Emission is debounced: redundant DECSETs and DECRESETs-while-already-disabled do NOT fire the callback
- 19 pure-JVM unit tests (JUnit + AssertJ) covering every case listed in the plan's `<interfaces>` block plus offset/length safety
- `Relay.kt` now constructs a `MouseSequenceParser` wired to `bridge.updateMouseReportingState` and invokes it on every newly-read byte range before the existing decode/encode/writeInput pipeline — bytes to the terminal emulator are byte-identical to pre-plan behaviour

## Task Commits

Each task committed atomically:

1. **Task 1: Create MouseSequenceParser with thorough unit tests** — `1283c1c4` (feat)
2. **Task 2: Wire MouseSequenceParser into Relay byte-read loop** — `373debb5` (feat)

## Files Created/Modified
- `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` — NEW: ~210-line stateful parser with license header, KDoc, private `Phase` enum, two mode flags, `onStateChange` callback dedup via `lastEmitted`, CSI parameter parsing helper
- `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` — NEW: 19 `@Test` methods — every DECSET/DECRESET mode, combined params, split-across-calls, ESC split from rest, plain text, unrelated CSIs, redundancy dedup, offset/length bounds
- `app/src/main/java/org/connectbot/service/Relay.kt` — MODIFIED: added `mouseSequenceParser` field (lines 56-58) forwarding to `bridge.updateMouseReportingState`, and call site `mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)` (lines 131-136) inside the `start()` read loop guarded by `if (bytesRead > 0)`. Downstream decode/encode/writeInput is untouched.

## Wiring summary

```
transport.read(sourceBuffer.array(), offset, length)
  -> mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)   // NEW: inspect only, no mutation
     -> bridge.updateMouseReportingState(newState)                        // NEW: on transitions
  -> decoder.decode(...) -> encoder.encode(...) -> bridge.terminalEmulator.writeInput(...)  // UNCHANGED
```

## Decisions Made
None — plan executed exactly as specified in the `<action>` blocks. All parser shape, state-machine structure, and integration call site were pre-baked into the plan.

## Deviations from Plan

None — plan executed exactly as written.

## Issues Encountered

- **Initial parser file failed `spotlessKotlinCheck`.** ktlint's `statement-wrapping` / `multiline-expression-wrapping` rules wanted blank lines between `when` arms and expanded single-line compound `if` branches onto multiple lines. Resolved by running `./gradlew spotlessApply`, re-running the 19-test suite (still passing), and then committing. The reformatted file is functionally identical — only whitespace and statement wrapping differ from the plan's exact text. Not tracked as a deviation because (a) the plan explicitly calls for `./gradlew spotlessApply` when lint fails, (b) no logic changed, and (c) no lint-suppress annotations were introduced.

## Verification Results

Plan `<verification>` checklist:

1. `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.MouseSequenceParserTest"` — PASS (19 tests, 0 failures, 0 errors)
2. `./gradlew compileOssDebugKotlin` — PASS (BUILD SUCCESSFUL in 3s)
3. `./gradlew testOssDebugUnitTest --tests "org.connectbot.service.*"` — PASS (BackupFilterTest 9/9 + MouseReportingStateTest 6/6 + MouseSequenceParserTest 19/19 = 34/34)
4. `./gradlew assembleOssDebug` — PASS (BUILD SUCCESSFUL in 44s; native + Kotlin + dex + package + assemble all green)
5. `grep -c "mouseSequenceParser" app/src/main/java/org/connectbot/service/Relay.kt` — 2 occurrences (field + call site) — ≥ 2 ✓

All `<success_criteria>` met:
- DECSET 1000/1002/1003 → `Enabled(X11_NORMAL)` ✓ (tests 1-3)
- DECSET 1006 → `Enabled(SGR_EXTENDED)` ✓ (test 4)
- DECRESET of any mouse mode → back to `Disabled` ✓ (tests 7, 9, 10)
- Sequences split across reads resolve ✓ (tests 10, 11; cross-call state machine verified)
- Bytes to `terminalEmulator.writeInput` unchanged ✓ (parser never mutates buffer; Relay diff is purely additive)
- All existing service-layer unit tests still pass ✓ (BackupFilterTest 9/9, MouseReportingStateTest 6/6)

## User Setup Required

None — no external service configuration required.

## Next Phase Readiness

Phase 2 is now complete end-to-end:
- `TerminalBridge.mouseReportingState: StateFlow<MouseReportingState>` observable by Phase 3/4 UI code
- Remote `ESC[?1000h` / `ESC[?1002h` / `ESC[?1003h` drives the StateFlow to `Enabled(X11_NORMAL)`
- Remote `ESC[?1006h` drives it to `Enabled(SGR_EXTENDED)` (overriding or combining with any legacy mode that is also set)
- Remote `ESC[?…l` DECRESETs roll the state back — if both flags clear, the StateFlow returns to `Disabled`
- Phase 3 (touch click forwarding) can subscribe to `mouseReportingState` and gate click forwarding on `Enabled(encoding)`
- Phase 4 (scroll gesture forwarding) can read the same StateFlow to decide alternate-screen vs main-screen behaviour

No blockers or concerns. MOUSE-03 and MOUSE-04 both satisfied behaviourally.

## Self-Check: PASSED

Verified:
- `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` exists; contains `class MouseSequenceParser`, `onStateChange: (MouseReportingState) -> Unit`, `fun parse(buffer: ByteArray, offset: Int, length: Int)`, `1000, 1002, 1003`, `1006`, `MouseEncodingFormat.SGR_EXTENDED`, `MouseEncodingFormat.X11_NORMAL`, `MouseReportingState.Disabled`
- `app/src/test/java/org/connectbot/service/MouseSequenceParserTest.kt` exists with 19 `@Test` methods (grep count confirmed against `testcase name=` in the JUnit XML report)
- `app/src/main/java/org/connectbot/service/Relay.kt` contains `private val mouseSequenceParser = MouseSequenceParser`, `bridge.updateMouseReportingState(newState)`, `mouseSequenceParser.parse(sourceBuffer.array(), offset, bytesRead)`, still contains `transport.read(sourceBuffer.array(), offset, length)` and `bridge.terminalEmulator.writeInput` (downstream pipeline preserved)
- Commit `1283c1c4` (Task 1) present in `git log`
- Commit `373debb5` (Task 2) present in `git log`

---
*Phase: 02-mouse-protocol-foundation*
*Completed: 2026-04-17*
