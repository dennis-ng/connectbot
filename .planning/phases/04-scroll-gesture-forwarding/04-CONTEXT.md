# Phase 4: Scroll Gesture Forwarding - Context

**Gathered:** 2026-04-21
**Mode:** `/gsd-discuss-phase 4 --auto` — Claude auto-selected the recommended option for every gray area
**Status:** Ready for planning

<domain>
## Phase Boundary

Forward two-finger-free vertical scroll gestures on the terminal canvas as mouse wheel events (`WHEEL_UP` / `WHEEL_DOWN`) to the remote host — but only when the remote application is on the **alternate screen buffer** AND has enabled mouse reporting. On the **main screen buffer** (e.g., a plain bash prompt), scroll gestures fall through to termlib's existing scrollback scrolling — ConnectBot does not intercept. Scroll direction is natural (content follows finger).

**Success criteria locked** (from ROADMAP.md):
1. On the alternate screen (vim, tmux, nano), swiping up/down sends mouse wheel events to the remote application
2. On the main screen (bash prompt), swiping up/down scrolls the local terminal scrollback buffer
3. Scroll direction feels natural (content follows finger direction)
4. In tmux, scroll gestures trigger scroll mode or navigate pane history

**In scope:** Vertical scroll gesture detection + alternate-screen buffer tracking (DECSET 1049 / 1047 / 47) + wheel-event byte encoding (WHEEL_UP/WHEEL_DOWN in both X11 NORMAL and SGR EXTENDED) + transport send path, all gated on `mouseReportingState` AND `alternateScreenActive`.

**Out of scope** (per REQUIREMENTS.md, Phase 3 deferred list, and scope guardrail):
- Horizontal scroll / pan (not in MOUSE-02 / MOUSE-05 / MOUSE-06 criteria)
- Mouse drag / motion tracking while button held (MOUSE-V2-02/03 — v2)
- Right-click / long-press mouse (MOUSE-V2-01 — v2)
- Pinch-to-zoom font size adjustment (FONT-V2-02 — v2; termlib handles zoom gesture itself)
- Modifier-key + wheel events (Shift/Ctrl/Alt + scroll — leave room in encoding API but do not wire)
- Changing termlib's scrollback behavior on the main screen (we rely on termlib's existing Scroll GestureType)
- Adding a settings toggle for scroll forwarding (always-on; remote apps gate via DECSET — consistent with Phase 3 D-07 policy)
- Modifying termlib (hard constraint carried from PROJECT.md / prior phases)

</domain>

<decisions>
## Implementation Decisions

### Alternate-Screen Buffer Detection

- **D-01:** Track alternate-screen state by parsing **DECSET / DECRESET 1049, 1047, 47** in the same byte pipeline that already parses mouse-mode DECSET in Relay. Add a new pure-JVM `AltScreenParser` class in `app/src/main/java/org/connectbot/service/AltScreenParser.kt` that mirrors `MouseSequenceParser` exactly: `Phase` enum state machine (NORMAL → AFTER_ESC → AFTER_CSI → IN_PRIVATE / IN_PUBLIC), cross-call resumption, byte-identical pass-through (the parser never mutates its input). Its single callback emits `Boolean` whenever the tracked state flips.
  - **Why not extend `MouseSequenceParser`?** Separation of concerns + atomic-commit granularity — matches the Phase 2 / Phase 3 precedent of creating new files rather than enlarging existing ones. A planner-led refactor to a shared `PrivateModeParser` is acceptable later if a third parser appears, but is NOT in Phase 4 scope.
  - **Termlib exposes no alternate-screen flag** (verified by decompiling `termlib-0.0.29.aar` — `TerminalEmulator` / `TerminalEmulatorImpl` have no public `isAlternateScreen` property; only `TerminalProperty` setters, which are app-input-only). Parsing the DECSET stream is the only app-layer path.
  - **Modes tracked:** `\x1b[?1049h` (xterm smcup + save cursor — used by vim / tmux / less / nano), `\x1b[?1047h` (xterm alt buffer only), `\x1b[?47h` (original VT alt buffer). Any one enabled → alternate screen active. All three disabled → main screen. The three modes can overlap (tmux uses 1049; a naïve app might use 47); track them with three booleans and OR them, identical to how `MouseSequenceParser` tracks legacy (1000/1002/1003) + SGR (1006) separately.

- **D-02:** Expose the flag on `TerminalBridge` as `val alternateScreenActive: StateFlow<Boolean>` (backing field `private val _alternateScreenActive: MutableStateFlow<Boolean>`, initial value `false`). Same exposure pattern as `mouseReportingState`. `AltScreenParser` is instantiated by `Relay` (alongside `MouseSequenceParser`) and drives `bridge._alternateScreenActive` through an `internal` setter when the flag flips.

- **D-03:** Relay wires the new parser additively, byte-identically to the Mouse parser wiring from Plan 02-02: call `altScreenParser.parse(buffer, offset, length)` BEFORE `terminalEmulator.writeInput(buffer, offset, length)`. Pass-through is byte-identical (no consumption, no reordering). Reset the parser state on Relay teardown only — cross-reconnect carry-over is not a concern because each session creates a fresh Relay.

### Scroll Gesture Interception

- **D-04:** Add a **second `awaitEachGesture` loop** inside a **sibling `pointerInput` modifier** on the same outer `Box` that wraps `Terminal(...)` in `ConsoleScreen.kt` (the Box introduced by Plan 03-02). Keep scroll and tap pointerInputs independent so neither blocks the other's gesture grammar. Multiple `pointerInput` modifiers on the same Box process pointer events in order; Compose fans each event to every block, so both can coexist.
  - **Why a sibling `pointerInput` rather than extending the tap loop?** Tap gesture (Plan 03-02) already uses `awaitFirstDown → waitForUpOrCancellation` + slop check to classify tap-vs-drag. Scroll detection needs the opposite classification (accept movement beyond slop on vertical axis). Folding both into one `awaitEachGesture` would tangle the state machine. Two small focused loops is cleaner.
  - **Gesture used:** `awaitPointerEventScope` with manual down → pointer-change loop, OR `detectVerticalDragGestures { change, dragAmount -> ... }`. Planner picks. `detectVerticalDragGestures` is the higher-level fit; it already implements the slop threshold + orientation lock we want.
  - **Consume behavior (REVISED 2026-04-21 post-implementation):** When both gates pass (`mouseReportingState is Enabled && alternateScreenActive`), **observe** drag events on `PointerEventPass.Initial` but do **NOT** consume them. termlib 0.0.32+ runs its own gesture classifier on `PointerEventPass.Main` that accumulates `positionChange()` deltas and transitions to `GestureType.Scroll` once cumulative pan crosses touchSlop — cancelling its long-press timer and clearing any in-progress selection natively. Consuming on Initial would make termlib's `awaitPositionChangeOrCancellation` return `null`, its accumulator would never fire, and the selection magnifier would show on every drag. When either gate fails, return early from the `pointerInput` so termlib's gesture handling runs unchallenged. **Requires `termlib >= 0.0.32` — see D-14.**

- **D-05:** **Single-finger vertical drag only.** Two-finger scroll and pinch-zoom stay with termlib (zoom uses a different GestureType). Horizontal drag is not intercepted (out of scope). Fling velocity is not used to generate extra wheel events beyond what the drag distance already produces — keeps semantics predictable across apps.

### Drag-to-Wheel Sensitivity

- **D-06:** **One wheel event per `cellHeightPx` of accumulated vertical drag.** Reuse `TerminalCellMetrics.computeCellMetrics(...)` from Phase 3 (same typeface + fontSize + density used for tap cell mapping) to get `cellHeightPx`; compute once at drag start, cache for the duration of that drag. Maintain a running accumulator `accumulatedDy` across pointer-change events in the same gesture; each time `|accumulatedDy| ≥ cellHeightPx`, emit one wheel event in the appropriate direction and subtract `cellHeightPx` (signed) from the accumulator. This gives ~1 remote-scroll tick per visual row of finger movement — matches user expectation in vim / tmux / less.
  - **Cell row, not cell column:** wheel events need a (row, col) anchor for encoding (xterm protocol); anchor at the **pointer's current cell position** using `TerminalCellMetrics.pixelToCell` (same helper as Phase 3 taps). tmux and vim use the position to decide which pane / window to scroll. If the pointer moves across cells mid-drag, use the latest cell at each emit — not a frozen starting cell.
  - **No rate limiting or debouncing:** accumulator + threshold is self-limiting. A slow drag emits fewer events; a fast drag emits more — matches physical-wheel feel.

### Wheel Event Encoding

- **D-07:** **Extend `MouseEventEncoder.kt`** — do not create a second encoder. Add two new enum entries to `MouseButton`:
  ```kotlin
  enum class MouseButton(val code: Int) {
      LEFT(0),
      WHEEL_UP(64),
      WHEEL_DOWN(65)
  }
  ```
  And add a new top-level helper next to `encodeClickPair`:
  ```kotlin
  fun encodeWheelEvent(direction: MouseButton, row: Int, col: Int, state: MouseReportingState): ByteArray?
  ```
  Returns `null` when `state is Disabled` (same null-gate contract as `encodeClickPair`). Callers must pass `WHEEL_UP` or `WHEEL_DOWN`; passing `LEFT` is an `IllegalArgumentException` (planner: decide whether to enforce at runtime or via a sealed subtype in Kotlin — a simple `require(direction == WHEEL_UP || direction == WHEEL_DOWN)` is fine).

- **D-08:** **Press-only encoding for wheel events** (xterm convention — wheels do not send release). Implementation:
  - **X11 NORMAL:** `ESC [ M <Cb+32> <Cx+32> <Cy+32>` with `Cb = 64` or `65`. Coordinate clamp `[1, 223]` carries over from click D-08.
  - **SGR EXTENDED:** `ESC [ < Cb ; Cx ; Cy M` with `Cb = 64` or `65`, `M` terminator only (no `m` — no release).
  - `MouseEventEncoder.encodeClick(...)` can be reused for X11 by passing `MouseEventType.PRESS` (button code = 64/65, release byte is not emitted — only one call per wheel tick). SGR needs a small branch because the current `encodeSgr(...)` handles only LEFT button; extend it to accept any `button.code`.
  - **Modifier bits** (Shift=4, Meta=8, Ctrl=16) are left at 0 in Phase 4 (no wheel-modifier gestures). The encoder API must leave room for them (Cb computed as `button.code or modifierMask`) so v2 modifier support is additive.

- **D-09:** **Existing tests** for `MouseEventEncoder.encodeClick` / `encodeClickPair` must continue to pass unchanged. Add new JUnit + AssertJ tests for `encodeWheelEvent` covering:
  - WHEEL_UP and WHEEL_DOWN in both encodings
  - X11 coordinate clamp at 223
  - `state is Disabled` → null
  - Byte-exact fixtures (e.g., WHEEL_DOWN at row=10, col=5, SGR: `ESC [ < 65 ; 5 ; 10 M` = `1B 5B 3C 36 35 3B 35 3B 31 30 4D`).

### Transport Send Path

- **D-10:** Add `TerminalBridge.sendMouseWheel(direction: WheelDirection, row: Int, col: Int)` method (public on bridge) mirroring `sendMouseClick`:
  1. Read `_mouseReportingState.value` and `_alternateScreenActive.value` — return silently if EITHER gate fails
  2. Map `WheelDirection.UP/DOWN` to `MouseButton.WHEEL_UP/WHEEL_DOWN`
  3. Call `encodeWheelEvent(...)` → bytes
  4. Ship via `transportOperations.trySend(TransportOperation.WriteData(bytes))` — reuses the existing injectString/sendMouseClick transport path
  5. Log `Timber.d("sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s", ...)` so the Phase 3 smoke-test observability pattern extends to Phase 4 (manual smoke matrix grep filter will pick up both call sites).
  - `WheelDirection` is a small public enum in the service layer (`UP`, `DOWN`) so UI callers don't need to know about `MouseButton` internals.
  - Unit-testable by injecting a fake `transportOperations` channel and fake `_alternateScreenActive` flow.

- **D-11:** **No changes to existing Phase 3 code paths.** `sendMouseClick` stays exactly as wired in Plan 03-02. The outer `Box` already exists. Adding scroll is additive: one new sibling `pointerInput` modifier, one new bridge method, one new encoder helper, one new parser.

### Natural Scroll Direction

- **D-12:** **Swipe up → `WHEEL_DOWN` (Cb=65); swipe down → `WHEEL_UP` (Cb=64).** Rationale: Compose pointer coordinates use top-left origin (Y grows downward), so `dragAmount > 0` = finger moving down the screen = wheel up (content scrolls up, revealing earlier lines — matches Phase requirement "content follows finger"). Sign convention:
  ```
  accumulatedDy += dragAmount       // Compose dragAmount: +down, -up
  while (accumulatedDy >= cellHeightPx) { emit WHEEL_UP;   accumulatedDy -= cellHeightPx }
  while (accumulatedDy <= -cellHeightPx) { emit WHEEL_DOWN; accumulatedDy += cellHeightPx }
  ```
  This matches iOS / Android platform-native scroll convention ("natural scroll" in macOS terms).

### Main-Screen Behavior (MOUSE-06)

- **D-13:** **ConnectBot does not intercept scroll on the main screen** — termlib's internal `Scroll` GestureType handles scrollback pan natively. Our scroll pointerInput only installs when `mouseReportingState is Enabled && alternateScreenActive`; otherwise the block returns early and termlib owns all pointer events unchallenged.
  - **Pitfall 1 resolution (2026-04-21):** On-device testing confirmed the original concern: termlib 0.0.29 classified slow drags as Selection (long-press fired before cumulative motion crossed slop) which ALSO blocked our Scroll classification on alt-screen because we were consuming Initial-pass events. Two corrective changes shipped:
    1. Bumped `termlib 0.0.29 → 0.0.34` to pick up upstream commit `c317301810` ("Fix the gesture detector always going to select") which adds a `panAccumulator` for cumulative slop detection.
    2. Removed all `change.consume()` calls from our sibling `pointerInput` so termlib's classifier actually receives `positionChange()` deltas and can do its job (see D-04 revision).

- **D-14:** **Minimum `termlib` version: 0.0.32** (pinned at 0.0.34 to additionally pick up scroll-braking, selection-clamp-on-shrink, and configurable-selection-color fixes). Downgrading below 0.0.32 will reintroduce the magnifier-on-drag bug because termlib's gesture classifier relies on per-frame slop checks that fail for slow drags. Version pinning lives in `gradle/libs.versions.toml`.

### Claude's Discretion

- Whether `detectVerticalDragGestures` (high-level) vs raw `awaitPointerEventScope` loop (low-level) is used in the scroll `pointerInput` — planner picks based on whether slop + orientation lock semantics of the high-level helper line up with the gate conditions.
- Exact structure of `MouseEventEncoder.encodeSgr` when generalizing to accept any button code — planner decides whether to keep `encodeSgr` as-is and add `encodeSgrWheel`, or refactor to a single parameterized method.
- Whether the `accumulatedDy` state lives as a `var` inside the `awaitPointerEventScope` coroutine (simplest) or as a mutable state hoisted above it — planner picks based on readability.
- Robolectric vs plain JUnit test harness split for `AltScreenParser` — parser is pure-JVM so plain JUnit is preferred (mirrors `MouseSequenceParserTest`).
- Whether `WheelDirection` is a new public enum in `service/` or folded into `MouseEventEncoder.kt` — planner picks.

</decisions>

<canonical_refs>
## Canonical References

**Downstream agents MUST read these before planning or implementing.**

### Existing Phase 2 Artifacts (directly consumed and extended by Phase 4)

- `app/src/main/java/org/connectbot/service/MouseSequenceParser.kt` — **Reference implementation** for `AltScreenParser`. Same `Phase` enum state machine, same cross-call resumption, same pass-through contract. Copy the structure; swap the tracked modes from 1000/1002/1003/1006 to 1049/1047/47.
- `app/src/main/java/org/connectbot/service/MouseReportingState.kt` — `MouseReportingState` sealed class and `MouseEncodingFormat` enum; Phase 4 reads `.value` in `sendMouseWheel` and branches on `encoding` inside `encodeWheelEvent`.
- `app/src/main/java/org/connectbot/service/Relay.kt` — Add `altScreenParser = AltScreenParser(bridge::setAlternateScreenActive)` alongside the existing `mouseSequenceParser`; call `altScreenParser.parse(buffer, offset, length)` in the same place `mouseSequenceParser.parse(...)` is called (byte-identical additive wiring).
- `.planning/phases/02-mouse-protocol-foundation/02-CONTEXT.md` — Phase 2 state-flow + DECSET parser contract. Phase 4 duplicates the pattern for alt-screen.

### Existing Phase 3 Artifacts (directly consumed and extended by Phase 4)

- `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` — **Extend** by adding `WHEEL_UP(64)` and `WHEEL_DOWN(65)` enum entries to `MouseButton`, adding `encodeWheelEvent(...)` helper, and generalizing `encodeSgr` to accept any button code. Existing `encodeClickPair` untouched — Phase 3 tests must stay green.
- `app/src/main/java/org/connectbot/service/TerminalCellMetrics.kt` — Reuse `CellMetrics`, `computeCellMetrics`, and `pixelToCell` as-is. No changes.
- `app/src/main/java/org/connectbot/service/TerminalBridge.kt` — Add `_alternateScreenActive: MutableStateFlow<Boolean>` + public `alternateScreenActive: StateFlow<Boolean>`. Add `sendMouseWheel(direction, row, col)` mirroring `sendMouseClick` (see `TerminalBridge.kt:541-548` for the reference shape). No changes to existing `sendMouseClick` / `injectString` methods.
- `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` — The outer `Box` (introduced by Plan 03-02, visible at `ConsoleScreen.kt:516-565`) is the mount point for the new sibling scroll `pointerInput` modifier. Read the existing tap loop (lines 519-563) — the new scroll loop lives next to it, NOT inside it.
- `.planning/phases/03-touch-click-forwarding/03-CONTEXT.md` §"Transport Send Path" and §"Claude's Discretion" — Phase 3 left the door open for wheel/scroll; Phase 4 walks through it.
- `app/src/test/manual/phase-03-mouse-click-smoke.md` — Template for the Phase 4 manual smoke matrix (Phase 4 will need its own matrix at `app/src/test/manual/phase-04-mouse-scroll-smoke.md`; same 9-row structure, same logcat observability pattern adjusted for `sendMouseWheel`).

### Files Phase 4 Will Create

- `app/src/main/java/org/connectbot/service/AltScreenParser.kt` — Pure-JVM, Robolectric-free parser for DECSET/DECRESET 1049 / 1047 / 47.
- `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` — JUnit + AssertJ, mirroring `MouseSequenceParserTest` structure.
- `app/src/test/java/org/connectbot/service/MouseEventEncoderWheelTest.kt` (or extend `MouseEventEncoderTest` in place — planner picks) — Byte-exact fixtures for wheel encoding.
- `app/src/test/manual/phase-04-mouse-scroll-smoke.md` — Manual smoke matrix for MOUSE-02 / MOUSE-05 / MOUSE-06 verification (tmux / vim / nano / less / bash + main-screen scrollback).

### Requirements & Protocol References

- `.planning/REQUIREMENTS.md` — **MOUSE-02** (scroll gestures forward as mouse wheel events with natural direction), **MOUSE-05** (alt-screen scroll → wheel events), **MOUSE-06** (main-screen scroll → local scrollback). These three requirements define the acceptance contract.
- `.planning/ROADMAP.md` §"Phase 4" — Goal + 4 success criteria + phase dependencies (depends on Phase 2 mouse state, NOT Phase 3 — but Phase 3's `MouseEventEncoder` / `TerminalCellMetrics` are prerequisites that are already merged).
- `.planning/PROJECT.md` §"Constraints" — "Mouse escape sequences must be written to the terminal stream without modifying the external termlib library" — carries over as the same hard constraint that shaped Phase 3's outer-Box strategy.

### External Protocol References (xterm — for alt-screen + wheel encoder implementation)

- xterm Control Sequences documentation (https://invisible-island.net/xterm/ctlseqs/ctlseqs.html):
  - §"Mouse Tracking" → **Wheel buttons:** `Cb = 64` = wheel up; `Cb = 65` = wheel down; modifier bits 4 (Shift), 8 (Meta), 16 (Ctrl) — v1 leaves modifiers at 0. Wheel events are press-only (no release counterpart in either X11 NORMAL or SGR EXTENDED).
  - §"DEC Private Mode Set (DECSET)" → **Alternate screen modes:** 
    - `CSI ? 47 h / l` — original VT alt buffer (smcup/rmcup without cursor save)
    - `CSI ? 1047 h / l` — xterm alt buffer, no cursor save
    - `CSI ? 1049 h / l` — xterm alt buffer + save cursor + clear alt screen (modern; used by vim / tmux / nano / less)
  - All three modes independently toggle alt-screen state; OR-fold the three booleans. DECRESET of any one flag only disables that flag — alt-screen remains active if another flag is still set (unlikely in practice but correct per spec).
- Phase 3's CSI grammar constants (ESC `0x1B`, CSI open `0x5B = '['`, private marker `'?' = 0x3F`, final byte `'h'` / `'l'`) are identical for alt-screen parsing — reuse them.

### termlib Surface (read-only — cannot modify)

- `Terminal(...)` composable (termlib 0.0.29 `TerminalKt`) — **does NOT expose** `onScroll` / `onScrollCallback` / `isAlternateScreen`. Only these gesture hooks are public: `onTerminalTap`, `onSelectionControllerAvailable`, `onHyperlinkClick`, `onImeVisibilityChanged`. Scroll must be caught at the outer Box.
- `GestureType` enum (internal to termlib): `Undetermined`, `Scroll`, `Selection`, `Zoom`, `HandleDrag`. termlib's `Scroll` GestureType handles scrollback pan when the outer app does not consume the drag — this is what makes MOUSE-06 work "for free."
- `TerminalEmulator.dimensions: TerminalDimensions` — provides `.rows` and `.columns` for pixel-to-cell clamping (reused from Phase 3).
- `TerminalCallbacks.pushScrollbackLine` / `popScrollbackLine` — termlib's scrollback is in the library, not the app; we do not call these directly. Mentioned here only as the internal evidence that scrollback-scroll is termlib's responsibility.

### Prior Phase Context (chronological)

- `.planning/phases/01-nerd-font-bundling/01-CONTEXT.md` — Font typeface pipeline (read by `TerminalCellMetrics`, indirectly relevant).
- `.planning/phases/02-mouse-protocol-foundation/02-CONTEXT.md` — **Primary Phase 4 dependency** — defines the DECSET parser pattern Phase 4 duplicates and the `mouseReportingState` StateFlow Phase 4 consumes.
- `.planning/phases/03-touch-click-forwarding/03-CONTEXT.md` — **Primary Phase 4 dependency** — defines `MouseEventEncoder` (extended here), `TerminalCellMetrics` (reused here), and the outer-Box + `pointerInput` mount strategy (duplicated for scroll).

</canonical_refs>

<code_context>
## Existing Code Insights

### Reusable Assets (from Phases 2 + 3 — all merged to main)

- **`MouseSequenceParser` pattern** (`app/src/main/java/org/connectbot/service/MouseSequenceParser.kt`): Pure-JVM state machine with `Phase` enum (NORMAL, AFTER_ESC, AFTER_CSI, IN_PRIVATE, IN_PUBLIC), cross-call state via class fields, `parse(buffer, offset, length)` entry point, `onStateChange` callback. **Duplicate this skeleton for `AltScreenParser`** — only the tracked flags and the derived state type differ.
- **`MouseEventEncoder.encodeClick(...)`** (`MouseEventEncoder.kt:60`): Already handles X11 NORMAL + SGR EXTENDED for LEFT button. Extend the `MouseButton` enum with WHEEL_UP(64) + WHEEL_DOWN(65); `encodeX11` just needs to not overwrite Cb with `X11_RELEASE_BUTTON(3)` when `MouseEventType.PRESS` (it already doesn't — wheel reuses PRESS); `encodeSgr` hardcodes `MouseButton.LEFT.code = 0` via `button.code` already — generalizes cleanly.
- **`encodeClickPair` null-gate contract** (`MouseEventEncoder.kt:130-139`): Returns `ByteArray?`, null when `state is Disabled`. Mirror this exactly for `encodeWheelEvent` so callers can ignore a no-op gate without an extra branch.
- **`TerminalCellMetrics.computeCellMetrics` + `pixelToCell`** (`TerminalCellMetrics.kt`): Already wired and tested in Phase 3. `cellHeightPx` is the sensitivity constant for D-06. `pixelToCell` provides the (row, col) anchor for the wheel event at the current pointer position.
- **`TerminalBridge.sendMouseClick` shape** (`TerminalBridge.kt:541-548`): 6 lines: read state, null-gate, encode, trySend, log. `sendMouseWheel` is the same shape with `encodeWheelEvent` and an extra `alternateScreenActive` gate.
- **Outer `Box` with `pointerInput(bridge, mouseReportingState)`** (`ConsoleScreen.kt:516-565`): Mount point for the new sibling scroll `pointerInput` modifier. Current structure:
  ```kotlin
  Box(
      modifier = Modifier
          .fillMaxSize()
          .pointerInput(bridge, mouseReportingState) { awaitEachGesture { ... tap ... } }
  ) {
      Terminal(...)
  }
  ```
  Phase 4 adds a second `.pointerInput(...)` (chained before or after the tap one — Compose evaluates modifiers left-to-right but dispatches pointer events in modifier order; planner verifies order doesn't affect correctness). Pattern:
  ```kotlin
  .pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) {
      if (mouseReportingState is Enabled && alternateScreenActive) {
          detectVerticalDragGestures { change, dragAmount -> ... emit wheel ... }
      }
  }
  ```

### Established Patterns (carry over from Phase 3 planning precedent)

- **Sealed/Enum + pure-JVM service classes**, tested with plain JUnit + AssertJ (Robolectric-free). `AltScreenParser`, `WheelDirection` enum, and `MouseEventEncoder` extensions all fit.
- **StateFlow on `TerminalBridge`** with `_camelCase` backing + `asStateFlow()` public — matches `fontSizeFlow`, `mouseReportingState`, `progressState`.
- **Observability:** every `send*` bridge method emits a `Timber.d(...)` log line with a stable format that the manual smoke matrix greps. `sendMouseWheel` must follow suit.
- **Pass-order gating on outer pointerInput** (Phase 3 D-01 / `ConsoleScreen.kt:525-526`): tap uses `PointerEventPass.Initial` when enabled, `PointerEventPass.Main` when disabled, so termlib's inner awaitFirstDown only wins when we don't want to handle the gesture. Scroll gating is simpler: install the pointerInput only when both gates pass (so termlib's gesture loop runs unchallenged when we don't want scroll). Planner picks whether to mirror the pass-order pattern or use modifier-composition gating — both work.
- **Phase manifest entries** (`-SUMMARY.md` per plan with `requires` / `provides` lists): Phase 4 plans must declare dependencies on 02-01, 02-02, 03-01, 03-02 artifacts.

### Integration Points

- **`Relay` additive parser wiring**: Wherever `MouseSequenceParser.parse(...)` is called today, `AltScreenParser.parse(...)` is called on the same bytes in the same order. No reordering of existing calls; no consumption; byte-identical pass-through to `terminalEmulator.writeInput`.
- **`ConsoleScreen` outer Box**: Sibling `pointerInput` modifier attached to the same Box that Phase 3 wraps around `Terminal(...)`.
- **`TerminalBridge` init block**: Initialize `_alternateScreenActive = MutableStateFlow(false)` alongside `_mouseReportingState`.
- **No new DI, no new gradle deps**: All new code uses existing Hilt singletons / Compose APIs / Kotlin stdlib.

### No Changes Needed

- **termlib**: Cannot modify (hard constraint). Scrollback scrolling on the main screen works via termlib's internal `Scroll` GestureType; we just don't intercept when gating conditions are unmet.
- **Phase 3 encoder click path, tap pointerInput, cell metrics, transport channel**: All stay byte-identical. Phase 4 is strictly additive.
- **`AbsTransport` / `SSH` / `Telnet` / `Local`**: Reuse `transportOperations` channel; no transport-layer changes.

</code_context>

<specifics>
## Specific Ideas

### Alt-screen DECSET byte recipes (for `AltScreenParserTest` fixtures)

- Enter alt-screen via vim (1049): `ESC [ ? 1 0 4 9 h` → `1B 5B 3F 31 30 34 39 68` — parser should emit `true`.
- Exit alt-screen (1049): `ESC [ ? 1 0 4 9 l` → `1B 5B 3F 31 30 34 39 6C` — parser should emit `false`.
- Enter via 1047: `1B 5B 3F 31 30 34 37 68` — parser emits `true`.
- Mixed: enter 1049, enter 1047, exit 1049 (1047 still active) → parser stays `true` until both fall. Matches `MouseSequenceParser`'s legacy/SGR OR-fold.
- Split across buffers: `1B 5B 3F 31` in one `parse(...)` call, `30 34 39 68` in the next → resume correctly, emit `true` on the second call.
- Irrelevant DECSET (e.g., `1B 5B 3F 32 35 68` for cursor visibility 25) → no state change, no emission.

### Wheel encoding byte recipes (for `MouseEventEncoderWheelTest` fixtures)

- WHEEL_DOWN at (row=10, col=5), SGR_EXTENDED: `ESC [ < 6 5 ; 5 ; 1 0 M` → `1B 5B 3C 36 35 3B 35 3B 31 30 4D`.
- WHEEL_UP at (row=1, col=1), SGR_EXTENDED: `ESC [ < 6 4 ; 1 ; 1 M` → `1B 5B 3C 36 34 3B 31 3B 31 4D`.
- WHEEL_DOWN at (row=10, col=5), X11_NORMAL: `ESC [ M <65+32> <5+32> <10+32>` → `1B 5B 4D 61 25 2A`.
- WHEEL_UP at (row=10, col=5), X11_NORMAL: `ESC [ M <64+32> <5+32> <10+32>` → `1B 5B 4D 60 25 2A`.
- X11 clamp: WHEEL_DOWN at (row=300, col=300) X11_NORMAL → coords clamped to 223, bytes `1B 5B 4D 61 DF DF`.

### Verification smoke tests (for Phase 4 manual matrix)

1. **vim** (alt-screen, mouse reporting on via `:set mouse=a`): open a long file, swipe up → lines scroll down (content follows finger); swipe down → scroll up (MOUSE-02, MOUSE-05).
2. **tmux**: run tmux with `set -g mouse on`, open a long log with `less`, swipe → less's scroll-mode engages (MOUSE-05, MOUSE-07-style confirmation for scroll).
3. **nano**: open a long file with `nano -m` (mouse support), scroll → page scrolls via wheel events.
4. **bash (main screen, plain prompt)**: fill screen with output, swipe → local scrollback viewer appears (termlib behavior; MOUSE-06).
5. **bash with mouse reporting** (e.g., `printf '\e[?1000h\e[?1006h'` then swipe): **should NOT forward** — gate requires alt-screen too. Verifies D-13 gate correctness.
6. **tmux with mouse off** (`set -g mouse off`): swipe → local scrollback (termlib). Verifies mouse-reporting gate even when alt-screen is active.
7. **Switch vim ↔ bash mid-session**: swipe at each transition and verify gate flips correctly. Relays state-flow recomputation end-to-end.
8. **Horizontal swipe in vim**: should NOT forward as wheel (no horizontal wheel in scope); vim may interpret as nothing.
9. **Fast fling**: verifies no wheel-event storm / no dropped events.

### Anti-patterns to avoid

- **Do NOT forward wheel events when on the main screen**, even if mouse reporting is enabled — breaks MOUSE-06 and surprises users reading long command output (bash doesn't expect wheel events).
- **Do NOT send a "release" for wheel events** — xterm protocol has no wheel release; remote apps will misparse a 4-byte sequence when they expect 3 (X11) or 5–10 chars (SGR).
- **Do NOT accumulate across gestures** — reset `accumulatedDy` to 0 on each new down event. Residual deltas from a previous drag would emit a spurious wheel event on the next tap (Phase 3 already taught us that taps-with-small-movement are common).
- **Do NOT cache `cellHeightPx` across taps/drags** — font size changes reactively (Phase 3 D-06 already established this); recompute at the start of each drag.
- **Do NOT intercept horizontal drags** — termlib may use them for selection or pane-handle drag (GestureType.HandleDrag); consuming them would break selection.
- **Do NOT write directly to transport from the Compose thread** — always go through `transportOperations.trySend(...)` (Phase 3 D-10 + D-11 carry over).

### Phase manifest — declared dependencies

Phase 4 plans must list:
- `requires: 02-01-PLAN — MouseReportingState StateFlow + MouseEncodingFormat enum (consumed in sendMouseWheel gate)`
- `requires: 02-02-PLAN — Relay DECSET parser wiring (duplicated additively for 1049/1047/47)`
- `requires: 03-01-PLAN — MouseEventEncoder (extended with WHEEL_UP/WHEEL_DOWN) + TerminalCellMetrics (reused for cellHeightPx and pixelToCell)`
- `requires: 03-02-PLAN — TerminalBridge.sendMouseClick pattern (mirrored in sendMouseWheel) + outer Box + pointerInput in ConsoleScreen (sibling scroll pointerInput added here)`

</specifics>

<deferred>
## Deferred Ideas

Surfaced during analysis but belong in other phases, v2, or are out-of-scope for Phase 4:

- **Right-click via long-press (MOUSE-V2-01)** — deferred to v2. `MouseButton` enum stays extensible (codes 1/2 reserved for middle/right).
- **Drag / motion tracking (MOUSE-V2-02 / MOUSE-V2-03)** — DECSET 1002 / 1003 button-event + any-event tracking. Phase 4 stays click-and-wheel only.
- **Horizontal scroll / pan** — no matching DECSET mode in standard xterm; would require app-invention. Not in MOUSE-02 / MOUSE-05 / MOUSE-06 acceptance.
- **Pinch-to-zoom font size via mouse wheel + Ctrl** — Ctrl+wheel is a common convention in modern terminals but termlib's Zoom GestureType already handles pinch. Modifier-key + wheel is v2.
- **Fling-velocity-based wheel storm** — Phase 4 uses cell-height-gated accumulation only. A fling would emit N events where N is proportional to drag distance, not extra events from velocity. Can be revisited if smoke tests show unsatisfying feel.
- **Settings toggle to disable scroll forwarding** — always-on, consistent with Phase 3 D-07 always-on click forwarding. Remote apps gate via DECSET.
- **Refactor `MouseSequenceParser` + `AltScreenParser` into a shared `PrivateModeParser`** — tempting but premature; Phase 4 stays focused on adding behavior, not refactoring. Revisit if a third parser appears.
- **Expose `alternateScreenActive` to UI / snackbar** — not required by any v1 requirement; Phase 4 stays headless on state exposure (bridge only, no UI surface).

</deferred>

---

*Phase: 04-scroll-gesture-forwarding*
*Context gathered: 2026-04-21*
