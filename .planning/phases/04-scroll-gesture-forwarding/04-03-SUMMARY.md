---
phase: 04-scroll-gesture-forwarding
plan: 03
subsystem: service+ui
tags: [mouse, wheel, terminal, compose, ui, bridge, android, kotlin, pointerinput, scroll]

# Dependency graph
requires:
  - plan: 04-01-PLAN
    provides: [AltScreenParser, TerminalBridge.alternateScreenActive StateFlow, Relay wiring for DECSET 1049/1047/47]
  - plan: 04-02-PLAN
    provides: [MouseButton.WHEEL_UP/WHEEL_DOWN, encodeWheelEvent top-level function, WheelDirection enum]
  - plan: 03-02-PLAN
    provides: [TerminalBridge.sendMouseClick pattern, outer Box + pointerInput in ConsoleScreen, TerminalCellMetrics reuse]
provides:
  - TerminalBridge.sendMouseWheel(direction: WheelDirection, row: Int, col: Int) public method
  - TerminalBridge.LOG_FORMAT_SEND_MOUSE_WHEEL companion const (stable smoke-matrix grep contract)
  - ConsoleScreen sibling scroll .pointerInput modifier on the outer Box
  - End-to-end scroll gesture → wheel byte path (both-gates-must-pass; MOUSE-06 fall-through via early-return no-consume)
affects: [04-04 manual smoke matrix (on-device verification of the 7 scroll-specific behavioral truths)]

# Tech tracking
tech-stack:
  added: []
  patterns:
    - "Sibling pointerInput modifier on the same outer Box (Compose multi-pointerInput dispatch semantics — both tap and scroll loops coexist without blocking each other's gesture grammar)"
    - "Two-gates-must-pass bridge method (StateFlow snapshot at call time — caller's gate is best-effort; bridge is authoritative per T-04-03)"
    - "Stable log format constant in companion object for smoke-matrix grep contract (protects observability from accidental field reordering)"
    - "Early-return via return@pointerInput WITHOUT change.consume() — MOUSE-06 fall-through pattern leveraging Compose's unconsumed-event dispatch to termlib's inner Scroll GestureType"
    - "Accumulator-based wheel quantization (one emit per cellHeightPx of drag) — inherits Phase 3's TerminalCellMetrics; naturally rate-limits emission"
    - "Orientation lock after touchSlop crossed (Pitfall 7 — horizontal drift must not emit wheel bytes)"

key-files:
  created:
    - app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseWheelTest.kt
  modified:
    - app/src/main/java/org/connectbot/service/TerminalBridge.kt
    - app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt

key-decisions:
  - "sendMouseWheel snapshots _mouseReportingState.value AND _alternateScreenActive.value INSIDE the method at call time (not by caller) — T-04-03 mitigation: authoritative gate is in the bridge, so a mid-drag DECSET/DECRESET flip is honored immediately"
  - "Used raw awaitEachGesture + manual accumulator loop (RESEARCH.md Example 4) rather than detectVerticalDragGestures — matches Phase 3 tap loop style, gives raw consume control, better reviewability"
  - "Installed pointerInput UNCONDITIONALLY with early-return body (per D-04 literal wording) — simpler than modifier-composition gating; MOUSE-06 fall-through depends on early-return happening BEFORE any consume call"
  - "Kept Phase 3 tap loop byte-identical (no re-indent, no restructure) — additive-only change per D-11; git diff shows only insertions in the ConsoleScreen block"
  - "Test file does NOT instantiate a real TerminalBridge (D-11: no new test infrastructure) — tests lock in the SPECIFICATION sendMouseWheel honors via direct encodeWheelEvent calls + a gate-contract helper fun"

patterns-established:
  - "LOG_FORMAT_SEND_MOUSE_WHEEL companion const as stable contract: any future refactor that renames the fields will fail the specification test `log format constant matches smoke matrix grep pattern`"
  - "Orientation lock pattern: track totalDx/totalDy until slop crossed, then lock to Orientation.Horizontal or Orientation.Vertical; consume-and-continue on Horizontal (leaves wheel untouched, but preempts termlib's selection handler)"
  - "change.consume() only AFTER forwarding path executes (line 648) — guards against termlib inner Scroll GestureType dual-engagement (T-04-04) while preserving MOUSE-06 fall-through when gates fail (no consume on early-return branch)"

requirements-completed:
  - MOUSE-02
  - MOUSE-05
  - MOUSE-06

# Metrics
duration: 30min
completed: 2026-04-20
---

# Phase 04 Plan 03: Scroll Gesture End-to-End Summary

**End-to-end scroll → wheel byte path delivered via TerminalBridge.sendMouseWheel (both-gates-must-pass contract) and a sibling scroll pointerInput on the ConsoleScreen outer Box (MOUSE-06 fall-through via early-return no-consume). 447/447 OSS-debug unit tests green including 7 new specification tests for sendMouseWheel; Phase 3 tap loop byte-identical; OSS debug APK assembles; spotless clean.**

## Performance

- **Duration:** ~30 min
- **Started:** 2026-04-20T17:49:00Z (post-worktree-reset + context load)
- **Completed:** 2026-04-20T18:17:32Z
- **Tasks:** 2 (Task 1 TDD RED → GREEN; Task 2 Compose UI integration)
- **Files created:** 1 (`TerminalBridgeSendMouseWheelTest.kt`)
- **Files modified:** 2 (`TerminalBridge.kt`, `ConsoleScreen.kt`)
- **Commits:** 3 (test RED, feat GREEN bridge, feat ConsoleScreen integration)

## Accomplishments

- **`TerminalBridge.sendMouseWheel(direction: WheelDirection, row: Int, col: Int)`** added (40-line insertion between `sendMouseClick` and `requestOpenTextInput`) — reads `_mouseReportingState.value` and `_alternateScreenActive.value` at call time, logs before gate checks (observability for ALL calls including rejected ones), returns early on `!altScreen`, maps WheelDirection → MouseButton exhaustively via `when`, delegates byte encoding to `encodeWheelEvent(...)` (null-gate on Disabled), ships via `transportOperations.trySend(TransportOperation.WriteData(bytes))`.
- **`LOG_FORMAT_SEND_MOUSE_WHEEL`** companion constant added (`"sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s"`) — stable contract for Plan 04-04's on-device logcat smoke matrix; protected by specification test.
- **Sibling scroll `.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize)`** added on the same outer Box as the Phase 3 tap loop — chained immediately after the tap modifier, before the closing `)` of the `modifier =` argument. Phase 3 tap loop at lines 519-564 UNCHANGED.
- **Both-gates-must-pass + Pitfall 4 guard** at the top of the scroll lambda: early-return via `return@pointerInput` when `NOT (Enabled AND altScreen)` OR when `cellHeightPx <= 0f`. No pointer events are consumed on early-return — termlib's inner `GestureType.Scroll` engages naturally (MOUSE-06 fall-through).
- **Orientation lock** after `touchSlop` crossed (Pitfall 7) — tracks `totalDx`/`totalDy`, locks to `Orientation.Horizontal` or `Orientation.Vertical` at slop, consume-and-continue when Horizontal (no wheel bytes), accumulate and emit when Vertical.
- **Natural-scroll accumulator** (D-12): `accumulatedDy += delta.y`; swipe down (dy > 0) emits `WHEEL_UP` per `+cellHeightPx`; swipe up (dy < 0) emits `WHEEL_DOWN` per `-cellHeightPx`. Row/col re-computed at each emit via `pixelToCell(change.position, metrics, dims)`.
- **`change.consume()`** per-iteration (line 648) when Vertical-locked — prevents termlib's inner Scroll gesture from ALSO engaging on emitted events (T-04-04 dual-engagement mitigation).
- **7 specification tests** in `TerminalBridgeSendMouseWheelTest` — direction mapping, gate contract (4-combination truth table), encoder null-gate, log format stability — all green.
- **447/447 OSS-debug unit tests** pass: 440 from pre-existing suite + 7 new = 447 (zero regressions in Phase 2/3 or Wave 1 of Phase 4).
- **OSS debug APK builds cleanly**; spotlessCheck exits 0.

## Task Commits

1. **Task 1 RED:** `test(04-03): add failing sendMouseWheel contract tests` — `3f810a7f`
2. **Task 1 GREEN:** `feat(04-03): add TerminalBridge.sendMouseWheel with both-gates-must-pass contract` — `18ef9568`
3. **Task 2:** `feat(04-03): add sibling scroll pointerInput for wheel forwarding with MOUSE-06 fall-through` — `32351b80`

## Files Created/Modified

- **`app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseWheelTest.kt`** (created, 146 lines) — 7 `@Test fun` methods. Does NOT instantiate a real `TerminalBridge` (per D-11 no-new-test-infrastructure rule). Tests lock in: (a) SGR byte prefix for WHEEL_UP/WHEEL_DOWN, (b) null-gate on Disabled, (c) the both-gates-must-pass truth table (Disabled/Disabled, Disabled/altScreen, Enabled/false, Enabled/true for both SGR and X11 encodings), (d) Cb=64/65 in the encoded bytes, (e) stable log format constant.
- **`app/src/main/java/org/connectbot/service/TerminalBridge.kt`** (modified, +40 lines, 0 deletions) — inserted `fun sendMouseWheel(...)` immediately after `sendMouseClick`'s closing brace; added `LOG_FORMAT_SEND_MOUSE_WHEEL` const to the existing `companion object`. No changes to existing fields, `sendMouseClick`, or any other method.
- **`app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt`** (modified, +87 lines, 0 deletions) — 3 new imports (`Orientation`, `positionChange`, `WheelDirection`); `val alternateScreenActive by bridge.alternateScreenActive.collectAsState()` inserted after `mouseReportingState` observer; sibling `.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) { ... }` modifier chained on the outer Box directly after the Phase 3 tap `.pointerInput(...)` block. Phase 3 tap loop byte-identical.

## Decisions Made

- **Raw `awaitEachGesture` + manual accumulator loop** chosen over `detectVerticalDragGestures` — per CONTEXT.md "Claude's Discretion" and RESEARCH.md recommendation: matches Phase 3 tap loop style, gives raw consume control (critical for MOUSE-06 fall-through precision), better reviewability.
- **Install pointerInput unconditionally + early-return body** (per D-04 literal wording) chosen over modifier-composition gating — simpler; the smoke matrix Row 1 in Plan 04-04 validates MOUSE-06 fall-through on a real device (Pitfall 1 decisive test). If that regresses, Plan 04-04 will open a contingency plan for the modifier-composition pivot.
- **Test file specification-only** (no bridge instantiation) — D-11 forbids new test infrastructure; the bridge's Hilt-wired constructor is over-scoped to mock for a unit test. The spec tests + Plan 04-04's manual smoke matrix together cover the observable contract.
- **`Initial` pass for `awaitFirstDown` AND `awaitPointerEvent`** — matches Phase 3 D-01 precedent (preempts termlib's Main-pass handler); required for `change.consume()` to actually pre-empt termlib's inner Scroll loop.
- **Orientation lock present** (Pitfall 7) — RESEARCH.md recommendation; small cost (3 vars + one `if`), big benefit (protects against horizontal-drag drift emitting spurious wheel events during a mis-targeted selection attempt).
- **Log BEFORE gate check** (line 558-561 — Timber.d before `if (!altScreen) return`) — deliberate: manual smoke matrix greps logcat to confirm gates ARE being evaluated as expected, not just that they pass. Mirrors Phase 3's `sendMouseClick` log-before-gate pattern.

## Deviations from Plan

**None — plan executed exactly as written.** Every must-have truth, artifact, and key-link from the plan frontmatter is present and verified. Every `<acceptance_criteria>` bullet is met (verified via the visual code-inspection grep gates below).

### Minor notes (not deviations)

- The plan's `<read_first>` section for Task 1 mentioned "`CellMetrics(val cellWidthPx: Float, val cellHeightPx: Float, val baselineOffsetPx: Float)`" — the actual `TerminalCellMetrics.kt` defines only two fields (`cellWidthPx`, `cellHeightPx`). This was a documentation hint in the plan `<interfaces>` block; it did not affect the implementation because I used only `cellHeightPx`.
- The plan's Task 2 `<action>` mentioned optionally adding `import androidx.compose.ui.input.pointer.AwaitPointerEventScope` — I verified `awaitPointerEvent` resolves correctly as a member of the implicit `AwaitPointerEventScope` receiver inside `awaitEachGesture`, so no explicit import was needed. Kotlin compile passed without it.
- Pre-existing Kotlin warning at `ConsoleScreen.kt:923:54` ("Unnecessary safe call on a non-null receiver of type 'TerminalBridge'") is unrelated to my changes — the line is in a region (around line 836 pre-change, shifted by my +87 additions) that predates this plan. Out-of-scope per the executor's deviation-rule scope boundary.

## Issues Encountered

**1. [Rule 3 — Blocking] Worktree not recognized as git root by app-versioning Gradle plugin**
- **Found during:** first test run (`./gradlew :app:testOssDebugUnitTest`)
- **Issue:** `io.github.reactivecircus.appversioning` v1.5.0 fails in a git worktree: `Android App Versioning Gradle Plugin works with git tags but root project 'agent-a945b424' is not a git root directory, and a valid gitRootDirectory is not provided.` Blocks ALL tasks that depend on `generateAppVersionInfoForOssDebug`.
- **Fix:** Used the existing init-script workaround at `/tmp/worktree-versioning-init.gradle.kts` (created by Plan 04-02's executor) via `./gradlew -I /tmp/worktree-versioning-init.gradle.kts ...`. The init script reflects `bareGitRepoDirectory` on the `appVersioning` extension to point at the main repo's `.git` directory.
- **Files modified:** none (init script pre-existed).
- **Verification:** `Generated app version code: 11003079. Generated app version name: "git-v1.10.3-79-g18ef9568".` — plugin succeeds; tests compile and run.
- **Committed in:** N/A (external tooling workaround, not committed).

**2. Environment setup: `JAVA_HOME` and `ANDROID_HOME` not exported in worktree shell**
- **Found during:** pre-gradle environment check
- **Fix:** Inlined `export JAVA_HOME=$HOME/.local/java/zulu17.64.17-ca-jdk17.0.18-macosx_aarch64 && export ANDROID_HOME=$HOME/.local/android-sdk && export PATH=$JAVA_HOME/bin:$PATH` into every gradle command. Same pattern as Wave 1 executors documented in `04-01-SUMMARY.md` and `04-02-SUMMARY.md`.
- **Files modified:** none.
- **Verification:** `java -version` reports `openjdk 17.0.18`; gradle runs successfully.

## User Setup Required

None specific to this plan. Build-environment exports (`JAVA_HOME`, `ANDROID_HOME`) and the init-script workaround are already documented in prior Phase 4 wave summaries.

## Verification Contract

**Automated (this plan):**

```
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalBridgeSendMouseWheelTest"
    → 7/7 tests green (exit 0)
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:testOssDebugUnitTest
    → 447/447 tests green (exit 0, no regression)
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:compileOssDebugKotlin
    → exit 0 (one pre-existing warning, unrelated)
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:assembleOssDebug
    → exit 0 (OSS debug APK builds)
./gradlew -I /tmp/worktree-versioning-init.gradle.kts :app:spotlessCheck
    → exit 0 (clean)
```

**Visual code-inspection gates (all passed):**

| Gate | Expected | Actual |
|------|----------|--------|
| `grep -c "fun sendMouseWheel" TerminalBridge.kt` | 1 | 1 ✓ |
| `grep -c "_alternateScreenActive.value" TerminalBridge.kt` | ≥ 2 | 3 ✓ |
| `grep -c "bridge.sendMouseWheel" ConsoleScreen.kt` | 2 | 2 ✓ |
| `grep -c "\.pointerInput(" ConsoleScreen.kt` | 2 | 2 ✓ |
| `grep -c "alternateScreenActive" ConsoleScreen.kt` | ≥ 2 | 3 ✓ |

**MOUSE-06 fall-through code-level cross-check (decisive validation is Plan 04-04 manual-smoke Row 1):**
Line 577 and line 586 both emit `return@pointerInput` BEFORE any `bridge.sendMouseWheel` (line 633, 645) or `change.consume()` (line 620, 648) — which is what lets termlib's inner Scroll GestureType see unconsumed events when gates fail.

**Manual verification (deferred to Plan 04-04 on-device smoke matrix):**

Per Blocker 3 resolution and the plan's Truth 8: the 7 scroll-specific behavioral truths (sibling pointerInput coexistence with Phase 3 tap loop, early-return gating, accumulator quantization, natural-scroll direction sign convention, Pitfall 4 guard, orientation lock, change.consume timing) are validated EXCLUSIVELY by Plan 04-04's on-device smoke matrix — no Compose UI instrumentation test was added (Phase 3 tap-loop precedent).

## Threat Mitigations Verified

| Threat ID | Mitigation | Verification |
|-----------|------------|--------------|
| T-04-03 | Gate StateFlow snapshot at call time (inside sendMouseWheel, not by caller) | `TerminalBridge.kt` sendMouseWheel reads `_mouseReportingState.value` and `_alternateScreenActive.value` on entry; test `sendMouseWheel gate contract - both gates must pass` locks in the truth table |
| T-04-03b | Direction spoofing blocked by exhaustive `when` over sealed WheelDirection enum | `when (direction) { UP -> WHEEL_UP; DOWN -> WHEEL_DOWN }` in sendMouseWheel (no else branch — compile fails if a new enum entry is added without handling). Defense-in-depth: encodeWheelEvent's `require(direction == WHEEL_UP || direction == WHEEL_DOWN)` |
| T-04-04 | Event storm bounded by cellHeightPx accumulator | Accumulator emits at most 1 wheel event per cellHeightPx of drag; no inner rate limit needed. Plan 04-04 Row 9 will verify empirically. |
| T-04-04b | Infinite loop when cellHeightPx == 0f | `if (cellHeightPx <= 0f) return@pointerInput` at line 586 — guard BEFORE awaitEachGesture is entered. |
| T-04-04c | Horizontal drift emits unwanted wheel bytes | Orientation lock after `touchSlop` crossed (lines 609-621); locked-Horizontal branch consumes-and-continues without emitting. |
| T-04-04d | Main-screen scroll regression (MOUSE-06) | Early-return via `return@pointerInput` (line 577) when `!Enabled || !altScreen` — NO `change.consume()` on this path, so termlib's inner Scroll gesture receives unconsumed pointer events and engages normally. Plan 04-04 Row 1 is the decisive test. |

## Next Phase Readiness

**Ready for Plan 04-04** (on-device manual smoke matrix):
- `adb logcat -v time | grep -E "(sendMouseWheel|updateAlternateScreenActive)"` — both bridge call sites (scroll-path emit + alt-screen state-flip) are logged
- Log format `sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s` — stable per specification test
- 9-row smoke matrix in `.planning/phases/04-scroll-gesture-forwarding/04-PATTERNS.md` §"phase-04-mouse-scroll-smoke.md" is ready to instantiate
- Scroll pointerInput is installed unconditionally with early-return body — Plan 04-04 Row 1 (main-screen bash swipe → termlib scrollback) is the Pitfall 1 decisive validator

**Contingency:** If Plan 04-04 Row 1 fails (main-screen scrollback regresses), open a follow-up plan implementing the modifier-composition gating strategy described in RESEARCH.md §Pitfall 1 — swap `.pointerInput(... early-return body ...)` for `remember { if (shouldIntercept) Modifier.pointerInput(...) else Modifier }`. This is a single-file, small change — no dependency on other plans.

**No blockers.** Wave 2 complete; orchestrator owns STATE.md and ROADMAP.md updates.

## Self-Check: PASSED

Verification of claims in this summary:

- **Files created/modified present on disk:**
  - `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseWheelTest.kt` (146 lines) — FOUND ✓
  - `app/src/main/java/org/connectbot/service/TerminalBridge.kt` contains `fun sendMouseWheel(` and `LOG_FORMAT_SEND_MOUSE_WHEEL` — FOUND ✓
  - `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` contains `bridge.sendMouseWheel(WheelDirection.UP, row, col)` and `.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize)` — FOUND ✓
- **Commits present in git log:**
  - `3f810a7f test(04-03): add failing sendMouseWheel contract tests` — FOUND ✓
  - `18ef9568 feat(04-03): add TerminalBridge.sendMouseWheel with both-gates-must-pass contract` — FOUND ✓
  - `32351b80 feat(04-03): add sibling scroll pointerInput for wheel forwarding with MOUSE-06 fall-through` — FOUND ✓
- **Test count:** 7/7 specification tests + 440 pre-existing = 447/447 OSS-debug unit tests green — VERIFIED ✓
- **Spotless:** clean (exit 0) — VERIFIED ✓
- **Assemble OSS debug APK:** BUILD SUCCESSFUL — VERIFIED ✓
- **No modifications to STATE.md or ROADMAP.md** — VERIFIED (`git status --short` clean, and no commit touches those files) ✓

## TDD Gate Compliance

- **RED gate:** `test(04-03): ...` commit `3f810a7f` — present ✓
- **GREEN gate:** `feat(04-03): add TerminalBridge.sendMouseWheel ...` commit `18ef9568` — present (after RED) ✓
- **REFACTOR gate:** skipped — GREEN implementation was already minimal and idiomatic; no cleanup needed.

Task 2 did not require TDD gates (per plan `<task type="auto">` without `tdd="true"` flag — Compose UI integration covered by manual smoke matrix per Blocker 3 resolution).

---

*Phase: 04-scroll-gesture-forwarding*
*Plan: 03*
*Completed: 2026-04-20*
