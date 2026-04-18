---
phase: 03-touch-click-forwarding
plan: 02
subsystem: terminal
tags:
  - mouse
  - terminal
  - compose
  - ui
  - android
  - kotlin

# Dependency graph
requires:
  - phase: 03-touch-click-forwarding
    provides: "MouseEventEncoder.encodeClickPair + TerminalCellMetrics.{computeCellMetrics, pixelToCell, CellMetrics}"
  - phase: 02-mouse-protocol-foundation
    provides: "TerminalBridge._mouseReportingState + mouseReportingState StateFlow (Disabled/Enabled)"
provides:
  - "TerminalBridge.sendMouseClick(row, col) public method — gates on mouseReportingState.value, emits a single concatenated press+release TransportOperation.WriteData via transportOperations (reuses the injectString transport path)"
  - "ConsoleScreen outer Box + pointerInput(bridge) { detectTapGestures(onTap) } wrapper around Terminal(...) — confirmed single-taps compute (row, col) via pixelToCell and forward to bridge.sendMouseClick when Enabled; handleTerminalInteraction() fires on every tap regardless of gate"
  - "End-to-end MOUSE-01 path from user finger → Compose tap → cell coord → CSI bytes → transport.write"
affects:
  - 03-03 (verification wave — manual smoke test validates Pitfall 1 parent/child gesture coexistence + MOUSE-07 compatibility with tmux/vim/nano/mc; logcat filter on Timber "sendMouseClick" confirms the tap path reaches the bridge)

# Tech tracking
tech-stack:
  added: []  # No new Gradle dependencies
  patterns:
    - "Outer pointerInput(bridge) { detectTapGestures(onTap = { offset -> ... }) } wrapper around termlib's Terminal composable for coordinate-aware tap capture (D-01)"
    - "Per-tap CellMetrics computation via computeCellMetrics(fontResult.typeface, fontSize, density) — picks up live font-size changes without pointer-handler restart (D-06)"
    - "State gate inside tap handler: branch on mouseReportingState is Enabled before forwarding; always call handleTerminalInteraction() regardless (D-02 UX invariant)"

key-files:
  created: []
  modified:
    - "app/src/main/java/org/connectbot/service/TerminalBridge.kt"
    - "app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt"

key-decisions:
  - "sendMouseClick is public (matches injectString sibling visibility and PATTERNS.md recommendation)"
  - "Body delegates fully to top-level encodeClickPair from Plan 03-01 — 3-line passthrough with only a Timber.d log for observability; no bridge-level test file (Strategy C) because encodeClickPair gate + concat are already covered by MouseEventEncoderTest tests 13-15"
  - "ConsoleScreen wraps Terminal(...) in a new inner Box (inside the existing outer Box that already hosts AnimatedVisibility, InlinePrompt, disconnect overlay) so the pointerInput modifier applies ONLY to the Terminal surface, not the keyboard / prompts / disconnect banner"
  - "pointerInput keyed on `bridge` (not Unit) per D-01 — handler restarts when multi-session switches bridges so the onTap lambda closes over the correct instance"
  - "handleTerminalInteraction() is called in BOTH gate branches (Enabled + Disabled) AND termlib's onTerminalTap still passes it. Double-fire is harmless (timer resets are idempotent) and preserves the UX invariant that any touch keeps the UI awake regardless of whether mouse-reporting is active"

patterns-established:
  - "Bridge-level mouse-tap wrapper: 3-line passthrough over a pure-JVM gate+concat helper, keeping per-bridge testing surface thin (same pattern used by Phase 2 updateMouseReportingState / relay wiring)"
  - "Compose pointer-intercept layer: outer Box's pointerInput handles the 'confirmed single-tap' subset while termlib's inner handler continues to process long-press, drag, multi-touch, hyperlink-click, selection, and zoom unchanged"

requirements-completed:
  - MOUSE-01

# Metrics
duration: 3min
completed: 2026-04-18
---

# Phase 03 Plan 02: Wire Mouse Tap Forwarding Summary

**Wires the pure-JVM primitives from Plan 03-01 into the live app — TerminalBridge.sendMouseClick(row, col) forwards encoded mouse bytes through the existing transportOperations channel, and ConsoleScreen wraps Terminal(...) in an outer pointerInput layer that translates confirmed single-taps into cell coordinates.**

## Performance

- **Duration:** ~3 min (wall clock)
- **Started:** 2026-04-18T04:00:04Z
- **Completed:** 2026-04-18T04:03:17Z
- **Tasks:** 2 (2 atomic commits)
- **Files modified:** 2 (both existing)

## Accomplishments

- `TerminalBridge.sendMouseClick(row: Int, col: Int)` inserted at **TerminalBridge.kt lines 541-548** (immediately after `injectString` at lines 522-530). Body is the exact 3-line passthrough specified in PATTERNS.md: read `_mouseReportingState.value`, Timber.d log for observability, call `encodeClickPair(row, col, state)` with `?: return` for the gate, then a single `transportOperations.trySend(TransportOperation.WriteData(bytes))`.
- `ConsoleScreen.kt` wraps the existing `Terminal(...)` call in a new `Box(Modifier.fillMaxSize().pointerInput(bridge) { detectTapGestures(onTap = ...) })`. The wrapper lives inside the existing outer Box (lines 473-616) so the pointer layer applies only to the terminal surface — the keyboard overlay, InlinePrompt, and disconnect banner siblings stay outside the intercept.
- `onTap` reads the captured `mouseReportingState` StateFlow, branches on `is MouseReportingState.Enabled`, computes `CellMetrics` per tap (D-06), maps `offset.x, offset.y` to `(row, col)` via `pixelToCell`, and forwards via `bridge.sendMouseClick(row, col)`. `handleTerminalInteraction()` is always called afterwards (D-02).
- All 5 acceptance-criteria grep checks passed for Task 1 and all 15 for Task 2. Full unit suite green (`./gradlew :app:testOssDebugUnitTest`). Spotless clean. `:app:assembleOssDebug` packages successfully — APK produced with the wiring live.
- Pitfall 1 (parent/child pointer coexistence under live termlib) is **NOT resolved in this plan**. Plan 03-03 carries the manual smoke test that validates the outer `detectTapGestures.onTap` actually fires when `DECSET 1000` is active, and applies fallback strategy (C) from RESEARCH.md if termlib's inner handler consumes the up event first.

## Task Commits

Each task was committed atomically (no TDD RED/GREEN split because coverage for the gate + concat behavior was landed in Plan 03-01's `MouseEventEncoderTest`):

1. **Task 1: `feat(03-02): add TerminalBridge.sendMouseClick wrapper`** — `7a7c0fbd`
2. **Task 2: `feat(03-02): wrap Terminal in outer pointerInput tap handler`** — `6cecb3d3`

## Files Created/Modified

- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — +18 lines, 0 deletions. New `sendMouseClick(row, col)` method inserted between `injectString` and `requestOpenTextInput`. Exact shape:
  ```kotlin
  fun sendMouseClick(row: Int, col: Int) {
      val state = _mouseReportingState.value
      Timber.d("sendMouseClick row=%d col=%d state=%s", row, col, state::class.simpleName)
      val bytes = encodeClickPair(row, col, state) ?: return
      transportOperations.trySend(
          TransportOperation.WriteData(bytes)
      )
  }
  ```
  No new imports (all symbols in the same `org.connectbot.service` package; `Timber` was already imported).

- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — +65 lines, -21 deletions. 5 new imports: `detectTapGestures`, `pointerInput`, `MouseReportingState`, `computeCellMetrics`, `pixelToCell`. 2 new state captures above the wrapper: `val mouseReportingState by bridge.mouseReportingState.collectAsState()` and `val density = LocalDensity.current`. The new inner Box + Terminal shape (preserves every existing Terminal parameter verbatim):
  ```kotlin
  Box(
      modifier = Modifier
          .fillMaxSize()
          .pointerInput(bridge) {
              detectTapGestures(
                  onTap = { offset ->
                      val state = mouseReportingState
                      if (state is MouseReportingState.Enabled) {
                          val metrics = computeCellMetrics(
                              fontResult.typeface,
                              fontSize,
                              density
                          )
                          val dims = bridge.terminalEmulator.dimensions
                          val (row, col) = pixelToCell(
                              offset.x,
                              offset.y,
                              metrics,
                              dims.rows,
                              dims.columns
                          )
                          bridge.sendMouseClick(row, col)
                      }
                      // Always reset title-bar + keyboard timers on any
                      // confirmed tap (D-02 — preserve UX invariant
                      // regardless of mouse-reporting gate state).
                      handleTerminalInteraction()
                  }
              )
          }
  ) {
      Terminal(
          terminalEmulator = bridge.terminalEmulator,
          modifier = Modifier
              .fillMaxSize()
              .padding(
                  bottom = if (keyboardAlwaysVisible) TERMINAL_KEYBOARD_HEIGHT_DP.dp else 0.dp
              ),
          typeface = fontResult.typeface,
          initialFontSize = fontSize.sp,
          keyboardEnabled = true,
          showSoftKeyboard = showSoftwareKeyboard,
          focusRequester = termFocusRequester,
          forcedSize = forceSize,
          modifierManager = bridge.keyHandler,
          onSelectionControllerAvailable = { selectionController = it },
          onTerminalTap = { handleTerminalInteraction() },
          onImeVisibilityChanged = { visible ->
              imeVisible = visible
          },
          onHyperlinkClick = { url ->
              openUrl(url)
          }
      )
  }
  ```

## Decisions Made

- **Task 1 committed as a single `feat` (not RED/GREEN)** — the plan marked Task 1 `tdd="true"` but also explicitly instructed "do NOT create `TerminalBridgeSendMouseClickTest.kt`" per PATTERNS.md Strategy C. The pre-existing Wave 1 `MouseEventEncoderTest` tests 13-15 ARE the RED/GREEN for the gate + concat; Task 1's 3-line passthrough is the GREEN wiring. Committing as one `feat` matched the actual structure.
- **`handleTerminalInteraction()` is called in BOTH gate branches plus termlib's `onTerminalTap`** — D-02 mandates the UX invariant (title bar + extra keyboard auto-hide reset on any user touch). Double-firing in the Disabled branch is acceptable (timer resets are idempotent) per CONTEXT.md "Claude's Discretion" note.
- **Inner Box placement vs the existing outer Box** — the existing outer Box at ConsoleScreen.kt:473 hosts Terminal AND AnimatedVisibility (keyboard), InlinePrompt, disconnect overlay as siblings. Wrapping that outer Box with our pointerInput would intercept taps on the keyboard / prompts too, which breaks their touch targets. Solution: introduce a NEW inner Box that wraps Terminal only, leaving the keyboard/prompt/overlay siblings untouched. Both layers share `Modifier.fillMaxSize()`.
- **Confirmed that `fontResult.typeface`, `fontSize`, `density` are all captured from the Compose closure at tap time** — CellMetrics is recomputed every tap (D-06), which means font-size changes mid-session are picked up without restarting the pointerInput handler. The `pointerInput(bridge)` key ensures the closure doesn't go stale when switching bridges.

## Deviations from Plan

- **Task 1 skipped the TDD RED/GREEN split** despite the plan's `tdd="true"` flag on the task element. Rationale: the plan's `<behavior>` note and PATTERNS.md Strategy C both explicitly say no bridge-level test file should be created (the `encodeClickPair` gate + concat is already covered by `MouseEventEncoderTest` tests 13-15 from Plan 03-01). A RED commit with no test file would be vacuous. Committing a single `feat(03-02)` matches the actual test strategy.

## Issues Encountered

- **None** — each `./gradlew` invocation (spotlessApply, testOssDebugUnitTest, compileOssDebugKotlin, assembleOssDebug, spotlessCheck) succeeded on first try.
- Pre-existing Kotlin compiler warning at `ConsoleScreen.kt:810` ("Unnecessary safe call on a non-null receiver of type 'TerminalBridge'") is unchanged by this plan and out of scope per deviation rules.

## Pitfall 1 Status — NOT Resolved in This Plan

RESEARCH.md Pitfall 1 flags that termlib's inner `awaitEachGesture` handler may consume the down event, causing our outer `detectTapGestures.onTap` to never fire when `DECSET 1000` is active. Wave 2 only wires the code — it does NOT verify that taps actually reach `sendMouseClick` on a live Android device / emulator. **Plan 03-03 carries the manual smoke test** (connect to a test VM, enable `tmux` mouse mode, filter logcat on `"sendMouseClick"`, tap the terminal). If the Timber log line never appears, Plan 03-03 applies fallback strategy (C) from RESEARCH.md (add a sibling `pointerInput` on the Initial pass that consumes the down when reporting is Enabled).

## User Setup Required

None — the code is pure wiring. Existing JDK 17 + Android SDK 36 + Compose BOM 2026.03.01 environment from Phase 2 / Plan 03-01 is sufficient.

## Verification Run Output

**Task 1 verify — service package unit tests:**
`JAVA_HOME=$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64 ANDROID_HOME=$HOME/.local/android-sdk ./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.*"`
**Result:** BUILD SUCCESSFUL in 11s (all Wave 1 MouseEventEncoderTest + TerminalCellMetricsTest + Phase 2 MouseSequenceParserTest + MouseReportingStateTest green).

**Task 2 verify — full unit suite + Spotless + APK:**
`JAVA_HOME=... ./gradlew :app:testOssDebugUnitTest :app:spotlessCheck`
**Result:** BUILD SUCCESSFUL in 18s.

`JAVA_HOME=... ./gradlew :app:assembleOssDebug`
**Result:** BUILD SUCCESSFUL in 6s. APK produced with Phase 3 wiring live.

`JAVA_HOME=... ./gradlew :app:compileOssDebugKotlin`
**Result:** BUILD SUCCESSFUL in 4s. Single pre-existing warning at ConsoleScreen.kt:810 (unrelated to this plan).

## Scope Preserved

No Wave 1 / Phase 2 files were touched — `git diff --name-only 7415d3d1..HEAD` shows exactly 2 files:

- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — modified (owns `sendMouseClick`)
- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — modified (owns tap handler wiring)

Untouched: `Relay.kt`, `MouseSequenceParser.kt`, `MouseReportingState.kt`, `MouseEventEncoder.kt`, `TerminalCellMetrics.kt`, their tests, `.planning/STATE.md`, `.planning/ROADMAP.md`.

## Next Phase Readiness

- Plan 03-03 (verification wave) can now exercise the full tap → cell → encoder → transport path against a live remote app (tmux, vim, nano, mc). Logcat filter on `Timber "sendMouseClick"` is the single reliable signal that taps reach the bridge.
- If the manual smoke test reveals Pitfall 1 (onTap never fires under DECSET 1000), Plan 03-03 applies fallback strategy (C) from RESEARCH.md — add a sibling `pointerInput` on `PointerEventPass.Initial` that consumes `down` when `mouseReportingState` is Enabled, so termlib's later `awaitFirstDown(requireUnconsumed = true)` skips and our outer `onTap` fires on the unconsumed up.
- No blockers for Plan 03-03.

## Self-Check: PASSED

Files modified (verified via `git diff --name-only`):
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — FOUND, contains `fun sendMouseClick(row: Int, col: Int)` at line 541
- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — FOUND, contains `.pointerInput(bridge)` and `detectTapGestures(` with `onTap = { offset ->` and `bridge.sendMouseClick(row, col)`

Commits verified in git log:
- `7a7c0fbd` — feat(03-02): add TerminalBridge.sendMouseClick wrapper — FOUND
- `6cecb3d3` — feat(03-02): wrap Terminal in outer pointerInput tap handler — FOUND

---

*Phase: 03-touch-click-forwarding*
*Completed: 2026-04-18*
