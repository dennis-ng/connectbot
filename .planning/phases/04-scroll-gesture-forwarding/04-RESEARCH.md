# Phase 4: Scroll Gesture Forwarding - Research

**Researched:** 2026-04-21
**Domain:** Compose multi-pointerInput coexistence + xterm wheel protocol + termlib scroll gesture + DECSET alt-screen parsing
**Confidence:** HIGH (xterm wheel spec, DECSET spec, termlib bytecode scroll-gesture structure, Compose BOM APIs) / MEDIUM (exact termlib scrollback UX on main-screen bash when a sibling Compose pointerInput is installed but does not consume — validated by on-device smoke test)

## Summary

Phase 4 is almost perfectly isomorphic to Phases 2 and 3 chained together: a new pure-JVM `AltScreenParser` mirrors `MouseSequenceParser` (just swap tracked modes from 1000/1002/1003/1006 to 1049/1047/47); an extended `MouseEventEncoder.encodeWheelEvent` reuses the X11/SGR dispatch that Phase 3 already proved byte-for-byte correct (just swap `Cb=0` for `Cb=64` or `Cb=65` and emit press-only — no release per xterm spec); a new `TerminalBridge.sendMouseWheel` mirrors `sendMouseClick` with one extra gate (`alternateScreenActive`); and a sibling `pointerInput` modifier on the existing outer `Box` in `ConsoleScreen.kt` accumulates vertical drag into cell-height quanta. No new Gradle dependencies, no new test harness, no termlib modification. All four plans can land with the same test-first, spotless-clean discipline that Phase 2+3 established.

The **two hard problems** are Compose pointer-event coexistence and the termlib scroll-gesture contingency:

1. **Compose multi-`pointerInput` coexistence.** The Phase 3 outer tap `pointerInput` uses an `awaitEachGesture` loop that opens on `PointerEventPass.Initial` when mouse reporting is `Enabled` (so termlib's inner `awaitFirstDown(requireUnconsumed = true)` skips) and on `PointerEventPass.Main` when `Disabled` (so termlib's Scroll/Selection/Zoom gestures still fire). Phase 4 adds a **sibling** `pointerInput` next to that one. Android's pointer-input system routes every pointer event to every `pointerInput` modifier on the same composable (confirmed [CITED: developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures]: "Consuming an event does not stop the event propagation to other composables. A composable needs to explicitly ignore consumed events instead."). So the tap loop and the scroll loop see the same events independently. The design implication: each loop must decide for itself when to consume and when to pass — they do not "fight" for events, but they can both act on the same change if neither checks `isConsumed`. The Phase 3 tap loop uses `slop` classification to bail out on drags — meaning it won't fire on a drag no matter what Phase 4 does. The Phase 4 scroll loop needs symmetric discipline: only act on vertical drag beyond slop, and consume so termlib's internal Scroll gesture (running in its inner Main-pass `awaitPointerEvent`) skips.

2. **Termlib's native scroll-gesture contingency (Pitfall 1 in CONTEXT.md).** Bytecode analysis of termlib 0.0.29's `TerminalKt$TerminalWithAccessibility$18$8$1$1$1` confirms termlib implements its own scrollback scroll via `GestureType.Scroll` + `Animatable<Float> scrollOffset` + `maxScroll` + `TerminalScreenState.scrollBy(deltaRows)` [VERIFIED: bytecode /tmp/gesture_disasm.txt offsets 1631-2002]. The switch into `Scroll` state is gated on `gestureType == Undetermined && !longPressJob.running && Offset.distanceSquared > touchSlopSquared` (bytecode 1631-1655). Once in Scroll state, termlib consumes the `PointerInputChange` at offset 2002. This confirms D-13's assumption: if our sibling `pointerInput` is NOT installed, vertical drag on a main-screen (bash, no DECSET) reaches termlib's inner gesture loop unconsumed → termlib decides Scroll → scrollback scrolls. But the locked design (D-04) installs the sibling `pointerInput` conditionally (`if mouseReportingState is Enabled && alternateScreenActive`); on a plain bash prompt that condition is false, the loop body does nothing (or the modifier is omitted entirely — planner choice). **BUT** the modifier itself still exists in the chain at composition time, which means every pointer event makes one extra dispatch hop through an empty `awaitEachGesture` body. This is observationally equivalent to "not installed" for termlib's perspective (no consume, no effect), but is technically not 100% byte-identical to Phase 3's current behavior. The on-device smoke test for MOUSE-06 is the decisive validation.

**Primary recommendation:** Implement per the locked decisions exactly as stated, with these specific implementation tactics:

- **Scroll detection loop:** Use a **raw `awaitEachGesture` + manual drag accumulation** loop keyed on `(bridge, mouseReportingState, alternateScreenActive, fontSize)`, NOT `detectVerticalDragGestures`. Rationale: (a) `detectVerticalDragGestures` auto-consumes the position change after slop crossed [CITED: composables.com/docs/androidx.compose.foundation/foundation/functions/detectVerticalDragGestures], which is correct behavior BUT it runs its own slop loop that may swallow the first drag event in ways hard to reason about alongside termlib's slop loop; (b) raw `awaitEachGesture` matches the Phase 3 tap loop idiom line-for-line — easier for reviewers; (c) the gate check `if (!gatesPass) return@awaitEachGesture` cleanly skips the loop body without consuming anything when gates fail, letting termlib's inner handler see unconsumed events.
- **Gate at the modifier call site, not inside the loop:** Per D-04, prefer `.pointerInput(keys) { if (gatesPass) awaitEachGesture { ... } }` (the inner block is skipped entirely when gates fail). Keying on `(bridge, mouseReportingState, alternateScreenActive, fontSize)` causes the block to restart when any gate flips, so a mid-session alt-screen enter/exit cleanly transitions the handler.
- **Alt-screen OR-fold:** `AltScreenParser` tracks `mode1049`, `mode1047`, `mode47` as three booleans, emits `true` when any is set and `false` when all are clear. Mirrors Phase 2 legacy/SGR OR-fold exactly.
- **Wheel encoder generalization:** Generalize `MouseEventEncoder.encodeSgr` to accept `button.code` directly (it already parameterizes on `button.code` via `MouseButton`, so this is just adding new enum entries). For X11, the existing `encodeX11` needs one tweak: when `eventType == PRESS && button in {WHEEL_UP, WHEEL_DOWN}`, do NOT apply the X11_RELEASE_BUTTON override (current logic already only applies on RELEASE, so this works naturally — no branch change needed; write a test to lock it in). Wheel events are always PRESS; the encoder API stays honest by letting callers pass `MouseEventType.PRESS` for wheels.
- **Four-plan structure:** 04-01 (AltScreenParser + Relay wiring + `_alternateScreenActive` StateFlow on bridge); 04-02 (MouseEventEncoder wheel extension + byte-vector tests); 04-03 (`TerminalBridge.sendMouseWheel` + `ConsoleScreen` sibling scroll pointerInput); 04-04 (manual smoke matrix). 04-01 and 04-02 are parallelizable; 04-03 depends on both; 04-04 depends on 04-03.

## User Constraints (from CONTEXT.md)

### Locked Decisions

**Alternate-Screen Buffer Detection**

- **D-01:** Create new `AltScreenParser` in `app/src/main/java/org/connectbot/service/AltScreenParser.kt`, mirroring `MouseSequenceParser` exactly (same `Phase` enum state machine: NORMAL → AFTER_ESC → AFTER_CSI → IN_PRIVATE / IN_PUBLIC). Tracks DECSET/DECRESET 1049, 1047, 47 independently via three booleans; OR-fold to derive active state. Pure-JVM; single callback emits `Boolean` on each flip.
- **D-02:** Expose `TerminalBridge.alternateScreenActive: StateFlow<Boolean>` with `private val _alternateScreenActive: MutableStateFlow<Boolean>(false)` backing field. Relay mutates via an `internal` setter on the bridge, matching the Phase 2 `updateMouseReportingState` pattern.
- **D-03:** Wire the parser into `Relay` additively: call `altScreenParser.parse(buffer, offset, length)` BEFORE `terminalEmulator.writeInput(...)`, same call site as `mouseSequenceParser.parse(...)`. Byte-identical pass-through.

**Scroll Gesture Interception**

- **D-04:** Add a **sibling `pointerInput` modifier** on the outer `Box` that already wraps `Terminal(...)` in `ConsoleScreen.kt` (introduced by Plan 03-02 at lines 516-565). The scroll `pointerInput` installs its `awaitEachGesture` loop ONLY when both `mouseReportingState is Enabled` AND `alternateScreenActive == true`. Otherwise the loop body is skipped entirely (or the modifier is chained but early-returns), so termlib's internal `Scroll` GestureType handles main-screen scrollback.
- **D-05:** Single-finger vertical drag only. Horizontal drag and pinch-zoom stay with termlib.

**Drag-to-Wheel Sensitivity**

- **D-06:** One wheel event per `cellHeightPx` of accumulated vertical drag. Reuse `TerminalCellMetrics.computeCellMetrics(typeface, fontSize, density)` and `pixelToCell(...)` from Phase 3. Compute `cellHeightPx` once at drag start; maintain `accumulatedDy` across pointer moves in the gesture; each time `|accumulatedDy| ≥ cellHeightPx` emit one wheel event and subtract the signed `cellHeightPx`. Reset `accumulatedDy = 0f` on each new down. Anchor each emitted event at the pointer's current cell (`pixelToCell`) — not a frozen starting cell.

**Wheel Event Encoding**

- **D-07:** Extend `MouseButton` enum with `WHEEL_UP(64)` and `WHEEL_DOWN(65)`. Add top-level `fun encodeWheelEvent(direction: MouseButton, row: Int, col: Int, state: MouseReportingState): ByteArray?` next to `encodeClickPair`. Generalize `encodeSgr` to accept any `button.code` (already parameterized — verify by reading code). Null-gate contract matches `encodeClickPair`: returns null when `state is Disabled`. Runtime `require(direction == WHEEL_UP || direction == WHEEL_DOWN)` enforcement.
- **D-08:** Press-only encoding for wheel events (xterm convention — no release). X11 NORMAL clamp `[1, 223]` carries from Phase 3 D-08.
- **D-09:** Existing `MouseEventEncoder` tests stay green. Add byte-vector tests for `encodeWheelEvent` covering both directions, both encodings, X11 clamp at 223, and `state is Disabled → null`.

**Transport Send Path**

- **D-10:** Add `TerminalBridge.sendMouseWheel(direction: WheelDirection, row: Int, col: Int)` mirroring `sendMouseClick`: read `_mouseReportingState.value` AND `_alternateScreenActive.value`, bail if either fails; map `WheelDirection → MouseButton`; call `encodeWheelEvent(...)`; push one `TransportOperation.WriteData(bytes)` via `transportOperations.trySend(...)`; `Timber.d("sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s", ...)`. `WheelDirection` is a small public enum (`UP`, `DOWN`) in the service package so UI callers don't touch `MouseButton` internals.
- **D-11:** No changes to Phase 3 code paths. Adding scroll is strictly additive.

**Natural Scroll Direction**

- **D-12:** Swipe up (Compose `dragAmount.y < 0`) → `WHEEL_DOWN` (`Cb=65`); swipe down (`dragAmount.y > 0`) → `WHEEL_UP` (`Cb=64`). Matches iOS/Android natural scroll convention. Implementation shape:
  ```
  accumulatedDy += dragAmount.y           // Compose: +down, -up
  while (accumulatedDy >=  cellHeightPx) { emit WHEEL_UP;   accumulatedDy -= cellHeightPx }
  while (accumulatedDy <= -cellHeightPx) { emit WHEEL_DOWN; accumulatedDy += cellHeightPx }
  ```

**Main-Screen Behavior (MOUSE-06)**

- **D-13:** ConnectBot does NOT intercept scroll on the main screen — termlib's internal `Scroll` GestureType handles scrollback pan natively. Our scroll `pointerInput` body is only entered when both gates pass; otherwise the pointer event falls through to termlib unchallenged. **Must verify on-device (Pitfall 1).**

### Claude's Discretion

- `detectVerticalDragGestures` (high-level, auto-slop) vs raw `awaitPointerEventScope`/`awaitEachGesture` loop (low-level) for scroll detection — planner picks. Research recommendation below: **raw `awaitEachGesture`** for reviewability and pass-order parity with the Phase 3 tap loop.
- Exact shape of generalized `encodeSgr` — research inspected existing code and confirms `encodeSgr` already parameterizes on `button.code`; a one-line change (extending `MouseButton` enum) is all that's needed. Generalizing `encodeX11` requires one branch tweak (see §Code Examples).
- `accumulatedDy` as a `var` inside the coroutine (simplest, Phase 3-style) vs hoisted mutable state. Research recommendation: **`var` inside the coroutine** — gesture-scoped, no cross-gesture leakage, no recomposition concerns.
- Whether `WheelDirection` is its own public enum or folded into `MouseEventEncoder`. Research recommendation: **separate public enum `WheelDirection`** in `service/` — keeps UI callers insulated from `MouseButton` internals and matches Phase 3's `MouseEventType` separation.

### Deferred Ideas (OUT OF SCOPE)

- Right-click via long-press (MOUSE-V2-01 — v2)
- Drag / motion tracking (MOUSE-V2-02 / MOUSE-V2-03 — v2)
- Horizontal scroll / pan (no matching DECSET mode; not in MOUSE-02 acceptance)
- Pinch-to-zoom (termlib's `Zoom` GestureType already handles; FONT-V2-02 in v2)
- Modifier keys + wheel events (Shift/Ctrl/Alt — leave encoder room, do not wire)
- Fling-velocity-based wheel storm (accumulator alone is sufficient)
- Settings toggle to disable scroll forwarding (always-on per D-07 precedent)
- Refactoring `MouseSequenceParser` + `AltScreenParser` into shared `PrivateModeParser` (premature)
- Exposing `alternateScreenActive` to UI/snackbar (headless state, bridge only)

## Phase Requirements

| ID | Description | Research Support |
|----|-------------|------------------|
| MOUSE-02 | Scroll gestures send mouse wheel up/down events to remote host with natural scroll direction (swipe up = scroll down, content follows finger) | Wheel byte encoding verified against xterm spec (§Code Examples Example 2); Compose dragAmount.y sign convention verified ([CITED: developer.android.com]); natural-scroll sign mapping D-12 matches iOS/Android convention |
| MOUSE-05 | On the alternate screen, scroll gestures forward as mouse wheel events to the remote app | `AltScreenParser` for DECSET 1049/1047/47 detection (§Pattern 1); `TerminalBridge.sendMouseWheel` gated on BOTH `mouseReportingState.Enabled` AND `alternateScreenActive` (D-10); termlib-observer pipeline confirms no alt-screen state exposed by emulator (§State of the Art, §Pitfall 2) |
| MOUSE-06 | On the main screen, scroll gestures scroll the terminal scrollback buffer instead of forwarding mouse events | Termlib bytecode confirms native `GestureType.Scroll` with `Animatable<Float> scrollOffset` + `TerminalScreenState.scrollBy(deltaRows)` [VERIFIED: /tmp/gesture_disasm.txt offsets 1631-2002]; our sibling `pointerInput` omits its body when gates fail, letting termlib's inner gesture loop handle scrollback unchallenged (D-13, §Pitfall 1 on-device validation) |

## Architectural Responsibility Map

| Capability | Primary Tier | Secondary Tier | Rationale |
|------------|-------------|----------------|-----------|
| DECSET/DECRESET 1049/1047/47 parsing | Service Layer (`AltScreenParser`, pure-JVM) | — | Byte-level protocol parsing; mirrors Phase 2 `MouseSequenceParser` placement; Robolectric-free unit tests |
| Relay pipeline integration | Service Layer (`Relay`) | — | Relay already parses inbound bytes into `terminalEmulator.writeInput`; `AltScreenParser.parse(...)` attaches at the same call site as `MouseSequenceParser.parse(...)` |
| Alt-screen state StateFlow | Service Layer (`TerminalBridge.alternateScreenActive`) | — | Central bridge coordinator; matches `mouseReportingState` StateFlow pattern |
| Wheel event byte encoding | Service Layer (`MouseEventEncoder`) | — | Pure-JVM encoder extension; byte-exact unit-testable; mirrors Phase 3 click encoding |
| Pixel-to-cell mapping for wheel anchor | Service Layer (`TerminalCellMetrics`) | — | Reuses Phase 3 helper as-is — no changes |
| Scroll gesture capture | UI Layer (`ConsoleScreen` outer Box sibling `pointerInput`) | — | Pointer events are Compose-only; sibling to Phase 3 tap loop |
| Drag-to-wheel accumulator | UI Layer (inside scroll `pointerInput`) | — | Coroutine-scoped `var`, gesture-lifetime; uses `TerminalCellMetrics.computeCellMetrics` per gesture start |
| Gate composition (mouseReporting × alternateScreen) | UI Layer (`pointerInput` key args) + Service Layer (`sendMouseWheel` read-through gate) | — | Two-layer gating: UI skips work when gates fail; bridge guard provides belt-and-suspenders for test-injected calls |
| Transport write path | Service Layer (`transportOperations` Channel) | Transport Layer (`AbsTransport.write`) | Unchanged from Phase 3 — reuses `injectString` plumbing |
| Main-screen scrollback | termlib internal (`GestureType.Scroll` + `Animatable<Float>`) | — | OUT OF OUR CODE; confirmed via bytecode; we just don't intercept |

## Standard Stack

### Core

| Library | Version | Purpose | Why Standard |
|---------|---------|---------|--------------|
| `androidx.compose.foundation` | from BOM 2026.03.01 | `awaitEachGesture`, `pointerInput`, `AwaitPointerEventScope`, `awaitPointerEvent`, `PointerEventPass` | Only supported path for pointer coexistence with termlib [VERIFIED: Phase 3 ConsoleScreen.kt:519-563 already uses these] |
| `androidx.compose.ui.input.pointer` | from BOM 2026.03.01 | `PointerInputChange`, `positionChange()`, `.consume()`, `.isConsumed` | Every drag event needs `positionChange()`; consume signals to termlib's inner loop [CITED: developer.android.com/reference/kotlin/androidx/compose/ui/input/pointer/PointerInputChange] |
| `androidx.compose.ui.geometry.Offset` | from BOM 2026.03.01 | `position` unpacking on `PointerInputChange` | Already in use by Phase 3 tap loop |
| `kotlinx.coroutines.channels.Channel` | 1.10.2 | `transportOperations.trySend(WriteData(bytes))` | Existing path — zero new plumbing [VERIFIED: TerminalBridge.kt:79, 522-548] |
| `timber.log.Timber` | 5.0.1 | `Timber.d(...)` for wheel event observability | Project convention (CLAUDE.md); Phase 3 `sendMouseClick` already uses this exact pattern [VERIFIED: TerminalBridge.kt:543] |

**No new Gradle dependencies required.** Everything is already on the project classpath [VERIFIED: gradle/libs.versions.toml + app/build.gradle.kts]. Compose BOM 2026.03.01 and termlib 0.0.29 are pinned.

### Supporting

| Library | Version | Purpose | When to Use |
|---------|---------|---------|-------------|
| JUnit | 4.13.2 | Unit test runner | All pure-JVM tests (parser, encoder) |
| AssertJ | 3.27.7 | Fluent assertions | Phases 2+3 used this exclusively — consistency |
| Mockito + mockito-kotlin | 5.23.0 / 6.3.0 | Mock `AbsTransport` + `transportOperations` for bridge tests, if planner chooses | Optional — see §Validation Architecture |

**Version verification:**
- `composeBom = "2026.03.01"` [VERIFIED: gradle/libs.versions.toml]
- `termlib = "0.0.29"` [VERIFIED: app/build.gradle.kts; .aar present in ~/.gradle/caches]
- `kotlinCoroutines = "1.10.2"` [VERIFIED: gradle/libs.versions.toml]
- Research last-confirmed against current project state 2026-04-21.

### Alternatives Considered

| Instead of | Could Use | Tradeoff |
|------------|-----------|----------|
| Raw `awaitEachGesture` + manual drag loop (recommended) | `detectVerticalDragGestures` | `detectVerticalDragGestures` auto-consumes position change after slop crossed [CITED: composables.com/docs/androidx.compose.foundation/foundation/functions/detectVerticalDragGestures] — helpful but may interact subtly with termlib's inner slop loop. Raw `awaitEachGesture` is idiomatic for this codebase (Phase 3 tap loop uses it) and gives explicit control over consume timing. |
| New `AltScreenParser` class (locked by D-01) | Extend `MouseSequenceParser` to also track 1049/1047/47 | Would couple two orthogonal state flows (mouse reporting + alt screen) in one parser. Separation of concerns favored; matches Phase 2/3 "one new file per new concern" pattern. A later refactor to a shared `PrivateModeParser` is pre-deferred (CONTEXT.md). |
| Extending `MouseEventEncoder` (locked by D-07) | New `WheelEventEncoder` | More code to maintain; wheel uses identical CSI M / CSI < framing as clicks — extension is ~20 lines vs a 100-line new file. |
| Separate `WheelDirection` enum (recommended) | Fold direction into `MouseButton.WHEEL_UP / WHEEL_DOWN` and expose `MouseButton` to UI | UI code shouldn't import `MouseButton` (service-layer concern). `WheelDirection` is the lightweight UI-facing adapter. |

**Installation:** No new dependencies.

## Architecture Patterns

### System Architecture Diagram

```
                    ┌──────────────────────────────────────────────────────┐
                    │                     INBOUND PATH                      │
                    │                                                       │
   transport.read ─►│  Relay.start() read loop                              │
                    │       │                                               │
                    │       ├─► mouseSequenceParser.parse(buf, off, len) ─► _mouseReportingState
                    │       │   (Phase 2 — tracks 1000/1002/1003/1006)        (UI observer)
                    │       │
                    │       ├─► altScreenParser.parse(buf, off, len) ────► _alternateScreenActive
                    │       │   (Phase 4 NEW — tracks 1049/1047/47)          (UI observer)
                    │       │
                    │       └─► (bytes unchanged) ──► terminalEmulator.writeInput(buf, off, len)
                    └──────────────────────────────────────────────────────┘

                    ┌──────────────────────────────────────────────────────┐
                    │                    OUTBOUND PATH                      │
                    │                                                       │
   Finger drag    ─►│  ConsoleScreen outer Box                              │
                    │    ├─► .pointerInput(tap-keys) { awaitEachGesture { ... tap loop (Phase 3) ... } }
                    │    └─► .pointerInput(scroll-keys) { if (gates) awaitEachGesture { ... } }   [NEW]
                    │                                                 │
                    │                                                 ▼ (inside loop)
                    │        ┌─────────────────────────────────────────────────────────┐
                    │        │  val state = mouseReportingState                         │
                    │        │  val altScreen = alternateScreenActive                   │
                    │        │  if (!(state is Enabled && altScreen)) return@gesture   │
                    │        │                                                          │
                    │        │  val metrics = computeCellMetrics(typeface, fontSize, density)
                    │        │  val dims = bridge.terminalEmulator.dimensions           │
                    │        │  var accumulatedDy = 0f                                  │
                    │        │                                                          │
                    │        │  val down = awaitFirstDown(requireUnconsumed=false, pass=Initial)
                    │        │  down.consume()                                          │
                    │        │                                                          │
                    │        │  while (pointer is down) {                               │
                    │        │    val event = awaitPointerEvent(pass=Initial)           │
                    │        │    val change = event.changes.first()                   │
                    │        │    accumulatedDy += change.positionChange().y           │
                    │        │    while (accumulatedDy >=  cellHeightPx) { emit UP;   accumulatedDy -= cellHeightPx }
                    │        │    while (accumulatedDy <= -cellHeightPx) { emit DOWN; accumulatedDy += cellHeightPx }
                    │        │    change.consume()                                      │
                    │        │  }                                                       │
                    │        └─────────────────────────────────────────────────────────┘
                    │                                                 │
                    │                                                 ▼ (per emit)
                    │         val (row, col) = pixelToCell(change.position.x, change.position.y, metrics, dims.rows, dims.columns)
                    │         bridge.sendMouseWheel(WheelDirection.UP | DOWN, row, col)
                    └──────────────────────────────────────────────────────┘
                                                             │
                                                             ▼
                    ┌──────────────────────────────────────────────────────┐
                    │   TerminalBridge.sendMouseWheel(direction, row, col)  │
                    │      1. if !(mouseReportingState is Enabled) return   │
                    │      2. if !alternateScreenActive.value return        │
                    │      3. val bytes = encodeWheelEvent(...)             │
                    │      4. transportOperations.trySend(WriteData(bytes)) │
                    │      5. Timber.d("sendMouseWheel ...")                │
                    └──────────────────────────────────────────────────────┘
                                                             │
                                                             ▼
                       transport.write(bytes) ──► SSH / Telnet / Local socket
                                                             │
                                                             ▼
                            Remote app: tmux / vim / nano / less
                                                             │
                                                             ▼
                                     (scrolls pane, moves cursor, enters copy-mode)


                    ┌─── MAIN-SCREEN FALL-THROUGH (MOUSE-06) ───────────────┐
                    │                                                       │
                    │  if gates fail (either disabled), scroll loop body    │
                    │  is skipped — no consume. Termlib's inner gesture     │
                    │  loop (bytecode: awaitFirstDown + slop + branch on    │
                    │  gestureType → GestureType.Scroll) sees unconsumed    │
                    │  drag, enters Scroll, animates scrollOffset, calls    │
                    │  TerminalScreenState.scrollBy(deltaRows) — scrollback │
                    │  scrolls natively, no app code involved.              │
                    └──────────────────────────────────────────────────────┘
```

### Component Responsibilities

| File (new or modified) | Responsibility |
|-------------------------|----------------|
| `app/src/main/java/org/connectbot/service/AltScreenParser.kt` (NEW) | Pure-JVM stateful CSI parser for DECSET/DECRESET 1049/1047/47. `onStateChange: (Boolean) -> Unit` callback with OR-fold semantics and emission dedup. Mirrors `MouseSequenceParser` byte-for-byte structurally. |
| `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` (NEW) | JUnit + AssertJ byte-vector + cross-call state-machine tests. Mirrors `MouseSequenceParserTest` structure. ~15-18 tests. |
| `app/src/main/java/org/connectbot/service/MouseEventEncoder.kt` (MODIFY) | Add `WHEEL_UP(64)` and `WHEEL_DOWN(65)` to `MouseButton` enum. Add top-level `encodeWheelEvent(direction, row, col, state): ByteArray?`. Verify `encodeSgr` is already parameterized on `button.code` (it is, line 108). Verify `encodeX11` works correctly: when `button.code != 0` and `eventType == PRESS`, the existing `encodeX11` uses `button.code` as-is for Cb — no branch change needed. |
| `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` (MODIFY — or new `MouseEventEncoderWheelTest.kt`) | Byte-vector tests for WHEEL_UP/WHEEL_DOWN in both encodings; X11 clamp at 223; `state is Disabled → null`; `require` enforcement on invalid direction. Planner picks file. Recommendation: extend existing file for locality. |
| `app/src/main/java/org/connectbot/service/WheelDirection.kt` (NEW — small file) | `enum class WheelDirection { UP, DOWN }`. Public, service-package. Could be co-located inside `MouseEventEncoder.kt` — planner picks (research recommends separate file for symmetry with `MouseReportingState.kt`). |
| `app/src/main/java/org/connectbot/service/TerminalBridge.kt` (MODIFY) | Add `_alternateScreenActive: MutableStateFlow<Boolean>(false)` + `val alternateScreenActive: StateFlow<Boolean>` + `internal fun updateAlternateScreenActive(active: Boolean)` — mirror `_mouseReportingState` pattern (lines 169-178, 1082-1084). Add `fun sendMouseWheel(direction: WheelDirection, row: Int, col: Int)` after `sendMouseClick` (line 548). |
| `app/src/main/java/org/connectbot/service/Relay.kt` (MODIFY) | Add `private val altScreenParser = AltScreenParser { bridge.updateAlternateScreenActive(it) }` next to `mouseSequenceParser` (line 56). Call `altScreenParser.parse(sourceBuffer.array(), offset, bytesRead)` next to `mouseSequenceParser.parse(...)` (line 135). Two-line delta. |
| `app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt` (MODIFY) | Add `val alternateScreenActive by bridge.alternateScreenActive.collectAsState()` next to `mouseReportingState` (line 494). Add a sibling `.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) { ... scroll loop ... }` BEFORE or AFTER the existing tap `.pointerInput(...)` on the outer Box (both orderings are equivalent per Android docs — events dispatch to every modifier; planner picks order). |
| `app/src/test/manual/phase-04-mouse-scroll-smoke.md` (NEW) | 9-row manual smoke matrix mirroring phase-03-mouse-click-smoke.md structure. Tmux/vim/nano/less scroll scenarios + MOUSE-06 main-screen regression + gate-flip + horizontal-drag no-op + fast-fling. |

### Recommended Project Structure

No new directories. Files land in existing `service/` and `ui/screens/console/` packages.

### Pattern 1: Pure-JVM CSI state machine (mirrors `MouseSequenceParser`)

**What:** A stateful CSI parser with a 5-state `Phase` enum, OR-folded mode flags, dedup-on-emit, and cross-call resumption. Pure Kotlin, zero Android deps, ~200 LoC.

**When to use:** For byte-level DECSET/DECRESET tracking where state must survive across `parse(...)` calls (because sequences can split across socket reads).

**Example:** (verbatim structural copy of `MouseSequenceParser.kt` with only tracked modes changed)

```kotlin
// Source: mirror of app/src/main/java/org/connectbot/service/MouseSequenceParser.kt
package org.connectbot.service

class AltScreenParser(
    private val onStateChange: (Boolean) -> Unit
) {
    private enum class Phase { NORMAL, AFTER_ESC, AFTER_CSI, IN_PRIVATE, IN_PUBLIC }

    private var phase: Phase = Phase.NORMAL
    private val paramBuffer: StringBuilder = StringBuilder()

    private var mode1049: Boolean = false
    private var mode1047: Boolean = false
    private var mode47: Boolean = false
    private var lastEmitted: Boolean = false

    fun parse(buffer: ByteArray, offset: Int, length: Int) {
        // IDENTICAL byte-pump to MouseSequenceParser.parse(...) — see that file lines 60-111.
        // Only handlePrivateFinal needs to branch on 1049/1047/47 instead of 1000/1002/1003/1006.
    }

    private fun applyDecset(params: IntArray) {
        var changed = false
        for (mode in params) {
            when (mode) {
                1049 -> if (!mode1049) { mode1049 = true; changed = true }
                1047 -> if (!mode1047) { mode1047 = true; changed = true }
                47   -> if (!mode47)   { mode47   = true; changed = true }
            }
        }
        if (changed) emitCurrentState()
    }

    private fun applyDecreset(params: IntArray) {
        var changed = false
        for (mode in params) {
            when (mode) {
                1049 -> if (mode1049) { mode1049 = false; changed = true }
                1047 -> if (mode1047) { mode1047 = false; changed = true }
                47   -> if (mode47)   { mode47   = false; changed = true }
            }
        }
        if (changed) emitCurrentState()
    }

    private fun emitCurrentState() {
        val next = mode1049 || mode1047 || mode47
        if (next != lastEmitted) {
            lastEmitted = next
            onStateChange(next)
        }
    }

    // parseParams, handlePrivateFinal, isParamByte, isFinalByte constants: COPY from MouseSequenceParser
}
```

### Pattern 2: Sibling `pointerInput` modifier (additive to Phase 3 tap loop)

**What:** Two independent `pointerInput` modifiers on the same `Box`, each with its own `awaitEachGesture` loop. Android pointer-input routes every event to every modifier [CITED: developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures — "Consuming an event does not stop the event propagation to other composables"]. Each loop decides independently when to consume.

**When to use:** When two gesture grammars (tap vs scroll) need different classifications of the same pointer stream. The alternative — folding both into one loop — tangles the state machine.

**Example:**

```kotlin
// Source: app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt
// Phase 3 tap loop is at lines 519-563 (already shipped). Phase 4 adds the scroll loop
// as a SEPARATE .pointerInput(...) chained on the same Box.
Box(
    modifier = Modifier
        .fillMaxSize()
        .pointerInput(bridge, mouseReportingState) {
            awaitEachGesture {
                // ... Phase 3 tap loop (unchanged) ...
            }
        }
        .pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) {
            // Phase 4 scroll loop — gated
            val state = mouseReportingState
            val altScreen = alternateScreenActive
            if (state !is MouseReportingState.Enabled || !altScreen) {
                return@pointerInput  // termlib handles main-screen scrollback
            }
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                // ... see §Code Examples for full body ...
            }
        }
) {
    Terminal(...)
}
```

### Pattern 3: Drag accumulator with per-gesture metrics capture

**What:** Compute `cellHeightPx` once at drag start (so a mid-gesture font-size change does not skew the accumulator mid-drag — unlikely but defensible). Accumulate `positionChange().y` across pointer moves. Emit a wheel event each time `|accumulated| >= cellHeightPx`, subtract signed `cellHeightPx`, continue.

**When to use:** Whenever you need "N physical units per emit" quantization on a continuous gesture.

**Example:**

```kotlin
// Source: composed from xterm wheel protocol + TerminalCellMetrics + Compose PointerInputChange API
val metrics = computeCellMetrics(fontResult.typeface, fontSize, density)
val cellHeightPx = metrics.cellHeightPx
var accumulatedDy = 0f
val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
down.consume()
val dims = bridge.terminalEmulator.dimensions

while (true) {
    val event = awaitPointerEvent(PointerEventPass.Initial)
    val change = event.changes.firstOrNull() ?: break
    if (!change.pressed) break
    accumulatedDy += change.positionChange().y
    while (accumulatedDy >= cellHeightPx) {
        val (row, col) = pixelToCell(change.position.x, change.position.y, metrics, dims.rows, dims.columns)
        bridge.sendMouseWheel(WheelDirection.UP, row, col)
        accumulatedDy -= cellHeightPx
    }
    while (accumulatedDy <= -cellHeightPx) {
        val (row, col) = pixelToCell(change.position.x, change.position.y, metrics, dims.rows, dims.columns)
        bridge.sendMouseWheel(WheelDirection.DOWN, row, col)
        accumulatedDy += cellHeightPx
    }
    change.consume()
}
```

### Anti-Patterns to Avoid

- **Do NOT cache `accumulatedDy` across gestures** — reset to `0f` on each `awaitFirstDown`. Residual accumulator from a previous drag would emit a spurious event at the start of the next.
- **Do NOT cache `cellHeightPx` across drags** — recompute at each drag start to stay correct after font-size changes (Phase 3 D-06 already established this).
- **Do NOT send a wheel "release"** — xterm protocol has no wheel release event; remote apps will misparse.
- **Do NOT intercept horizontal drag** — termlib may use it for `HandleDrag` (selection handle); consuming it would break selection.
- **Do NOT consume the `down` event with `pass = Main`** — the Phase 3 tap loop uses `Initial` pass when reporting is enabled; Phase 4's scroll loop should use the SAME `Initial` pass pattern when gates pass, so termlib's inner `awaitFirstDown(requireUnconsumed = true)` sees a consumed down and skips its own gesture dispatch entirely.
- **Do NOT write bytes directly to transport from the Compose thread** — always push through `transportOperations.trySend(...)` (Phase 3 D-10/D-11 carry over).
- **Do NOT rely on `detectVerticalDragGestures` auto-consume in the presence of a sibling tap loop without testing** — tap loop uses `awaitFirstDown(requireUnconsumed = false)` so it sees the down regardless, but the moves-after-slop consume behavior may cause subtle interaction. If planner picks `detectVerticalDragGestures` anyway, add a test case that exercises slop-crossing with tap loop also installed.

## Don't Hand-Roll

| Problem | Don't Build | Use Instead | Why |
|---------|-------------|-------------|-----|
| CSI private-mode byte parsing | Regex / ad-hoc string matching | Phase 2 `MouseSequenceParser` pattern (Phase enum + byte-pump + dedup) | Cross-call state, parameter list `;` parsing, `ESC[` sequence boundaries are all handled correctly in the existing parser. Copy the structure, change the tracked modes. |
| Byte encoding of CSI M / CSI < | New encoder class | Existing `MouseEventEncoder` (extended with new button codes) | Phase 3 already verified X11 and SGR byte layouts against xterm spec; wheel reuses the same CSI framing with different `Cb`. |
| Pixel-to-cell mapping | Hand-computed `offset.x / cellWidth` | Existing `TerminalCellMetrics.pixelToCell` | Phase 3 verified the formula + clamp + origin handling (no border subtraction — termlib uses `Modifier.border` which does not pad). |
| Tap-vs-drag classification inside scroll loop | Manual slop + timeout state | Leave classification to termlib's inner handler OR to the dedicated tap `pointerInput` — scroll loop should ONLY act on vertical drag beyond slop | The Phase 3 tap loop already handles the "confirmed tap" case with its own slop+timeout. The scroll loop only cares about drag; let the two loops silently agree (tap wins on small moves, scroll wins on large vertical moves, termlib wins on everything else). |
| Scrollback pan on main screen | A second pointerInput for main-screen scroll | termlib's internal `GestureType.Scroll` (bytecode-verified) | Termlib has `Animatable<Float> scrollOffset` + `maxScroll` + `TerminalScreenState.scrollBy(deltaRows)` built in. We cannot modify termlib; we don't need to. |
| Alternate-screen state from terminal emulator | Reflection / subclassing `TerminalEmulatorImpl` | `AltScreenParser` app-layer observation | `TerminalEmulator` interface has no `isAlternateScreen` property [VERIFIED: bytecode of TerminalEmulator.class]. Observation via DECSET parsing is the only sanctioned app-layer path. |

**Key insight:** Every Phase 4 capability has a canonical pattern already in the codebase. The phase is essentially "copy `MouseSequenceParser` → `AltScreenParser`, add two enum entries + one function to `MouseEventEncoder`, add one StateFlow + one method to `TerminalBridge`, add one sibling `pointerInput` to `ConsoleScreen`." The hard problems are all in the seams (pointer coexistence, alt-screen semantics edge cases, on-device UX), not in any single piece of code.

## Runtime State Inventory

Phase 4 is additive greenfield — no renames, no migrations, no cached state.

| Category | Items Found | Action Required |
|----------|-------------|------------------|
| Stored data | None — verified by reviewing Phase 4 scope (no DB entity changes, no SharedPreferences keys added, no Room migrations) | — |
| Live service config | None — no external services | — |
| OS-registered state | None — app-only | — |
| Secrets/env vars | None | — |
| Build artifacts | None — Gradle incremental will pick up new files | — |

## Common Pitfalls

### Pitfall 1: termlib main-screen scrollback breaks when sibling `pointerInput` is installed

**What goes wrong:** On a plain bash prompt (no DECSET mouse, no DECSET alt-screen), the user swipes vertically, expecting termlib's native scrollback to engage. Instead, scrollback doesn't move — the gesture appears to be swallowed by our sibling `pointerInput` even though its body returns early.

**Why it happens:** Multiple `pointerInput` modifiers on the same Box all receive every pointer event [CITED: developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures]. If our scroll `pointerInput` enters `awaitEachGesture` at all (even to return early), it may still be hooked into the pointer dispatch, and its presence alters Compose's pointer-change routing in subtle ways. Additionally, the Phase 3 tap `pointerInput` uses `PointerEventPass.Initial` and consumes the down event when mouse reporting is Enabled (Phase 3 D-01 mitigation); if mouse reporting is Disabled (plain bash), the tap loop uses Main pass and does NOT consume, so termlib's inner handler still sees events. Phase 4's scroll loop, if keyed correctly and early-returning, does not add a new consume — but we haven't proven this on-device.

**How to avoid:**
1. Use **modifier-composition gating** so the scroll `pointerInput` is entirely absent from the chain when gates fail — NOT "always install, early-return in body":
   ```kotlin
   val baseMod = Modifier.fillMaxSize().pointerInput(bridge, mouseReportingState) { /* tap loop */ }
   val finalMod = if (mouseReportingState is Enabled && alternateScreenActive) {
       baseMod.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) { /* scroll loop */ }
   } else baseMod
   Box(modifier = finalMod) { Terminal(...) }
   ```
   This guarantees termlib sees identical-to-Phase-3 pointer routing when either gate fails.

2. **OR** install unconditionally with an early-return and smoke-test main-screen scrollback on-device. If it regresses, pivot to the modifier-composition strategy.

3. The Phase 4 manual smoke matrix MUST include a "main-screen bash, vertical swipe, observe scrollback scroll" row and a "mouse reporting enabled but NOT alt-screen (e.g., `printf '\e[?1000h'` at bash), vertical swipe, confirm termlib scrollback still works" row.

**Warning signs:** Scrollback does not scroll on main screen; termlib's magnifier does not appear on long-press; cross-pane swipe in tmux with mouse off silently drops.

**Recommended planner action:** Start with unconditional install + early-return (simpler, matches D-04 literal wording). Verify in smoke test. If smoke test Row "main-screen scrollback" fails, switch to modifier-composition strategy via `Modifier.then(...)` or a `val scrollMod = if (gates) Modifier.pointerInput(...) else Modifier`.

### Pitfall 2: Termlib's internal scroll uses `Animatable<Float>` — our sibling scroll interacts with its animation

**What goes wrong:** When user toggles alt-screen mid-drag (rare but possible), the sibling scroll loop and termlib's inner Scroll gesture may simultaneously try to act on the same drag events.

**Why it happens:** Termlib's inner gesture loop [VERIFIED: /tmp/gesture_disasm.txt offsets 1887-2002] wraps its scroll action in `coroutineScope.launch { scrollOffset.animateTo(newOffset) }` while also directly setting `screenState.scrollBy(deltaRows)`. If our scroll loop runs on Initial pass and consumes the drag change, termlib's Main-pass handler sees a consumed change; since termlib uses `awaitFirstDown(requireUnconsumed = true)` at the top of its gesture loop [VERIFIED: bytecode 191 call `awaitFirstDown$default`], it will SKIP the gesture entirely when we've consumed the down — which is what we want. But during an in-progress termlib scroll, mid-drag alt-screen toggle would switch from "termlib scrolling" to "us emitting wheel events for the remainder of the drag." This is an edge case.

**How to avoid:** Accept the edge case. Mid-drag alt-screen toggle is a pathological scenario (a user is dragging on bash while the remote simultaneously enters vim — physically implausible). Document the behavior: the drag that spans a mid-gesture alt-screen enter will be handled by whichever handler first sees the down event; subsequent moves go to whichever handler acted on the down. Since our loop keys on `alternateScreenActive`, a `StateFlow` flip mid-gesture would RESTART the `pointerInput` block, cancelling the in-flight gesture. This is a Compose feature, not a bug.

**Warning signs:** Drag that spans an alt-screen state change gets cut short or duplicated. Log `Timber.d("altScreen flipped mid-drag")` in the state flow observer to detect.

**Recommended planner action:** Keep `alternateScreenActive` in the `pointerInput` key tuple so restarts happen cleanly. Add a test case to `AltScreenParserTest` that exercises DECRESET 1049 immediately after DECSET 1049 (simulating a quick enter/exit). No behavioral change needed.

### Pitfall 3: `detectVerticalDragGestures` auto-consumes the first drag event after slop

**What goes wrong:** If the planner chooses `detectVerticalDragGestures` instead of raw `awaitEachGesture` (Claude's Discretion), the first drag event after slop is crossed is silently consumed by the library itself [CITED: composables.com/docs/androidx.compose.foundation/foundation/functions/detectVerticalDragGestures: "will consume the position change automatically once the touch slop has been crossed"]. This may interact badly with the Phase 3 tap loop's slop check (which uses the same `positionChange()` to classify tap vs drag).

**Why it happens:** `detectVerticalDragGestures` enforces its own slop threshold before calling the callback. That pre-callback slop accumulation is invisible to the sibling tap loop.

**How to avoid:** Use raw `awaitEachGesture` per the research recommendation. If planner insists on `detectVerticalDragGestures`, add an explicit acceptance test: install both loops, synthesize a vertical drag of exactly slop + 1 pixel, assert tap loop does NOT emit `sendMouseClick`, assert scroll loop does emit `sendMouseWheel`.

**Warning signs:** Phase 3 tap test Row 1 (tap-with-small-movement) starts failing after Phase 4 lands.

**Recommended planner action:** Raw `awaitEachGesture` (research recommendation). Mirror the Phase 3 tap loop's structure for reviewability.

### Pitfall 4: `cellHeightPx == 0f` (font not yet loaded) → divide by zero / infinite loop

**What goes wrong:** If the user drags before the font has finished loading, `computeCellMetrics` returns `CellMetrics(cellWidthPx = 0f, cellHeightPx = 0f)` (because `measureText("M")` on an empty Paint returns 0). The accumulator loop `while (accumulatedDy >= cellHeightPx)` becomes `while (accumulatedDy >= 0f)` with `accumulatedDy -= 0f` — infinite loop emitting wheel events until the system crashes.

**Why it happens:** The Phase 1 font bundling promises MesloLGS NF loads synchronously from assets, but the Google flavor also supports downloadable fonts which load asynchronously. `TerminalFont*` utilities may return a placeholder typeface during load.

**How to avoid:** Add a guard `if (metrics.cellHeightPx <= 0f) return@awaitEachGesture` at the top of the scroll loop body (after capturing metrics and before entering the drag loop). This is a belt-and-suspenders check — in practice font is always loaded by the time user is interacting, but the cost of the guard is one comparison.

**Warning signs:** App freezes on first scroll attempt; Timber log shows thousands of `sendMouseWheel` calls in milliseconds.

**Recommended planner action:** Add the guard unconditionally. Add a `TerminalCellMetricsTest` or `ConsoleScreen` integration test that simulates `cellHeightPx == 0f` and verifies no wheel events are emitted.

### Pitfall 5: Mid-drag `mouseReportingState` or `alternateScreenActive` flip restarts the pointerInput and drops the drag

**What goes wrong:** User starts swiping on an alt-screen vim; the remote app (rare but possible) sends DECRESET 1049 mid-drag. The Compose `pointerInput` keys include `alternateScreenActive`, so the state flip causes the whole `pointerInput` block to restart — the in-flight drag is cancelled mid-gesture. The user's finger is still on screen but no more wheel events emit for the rest of the stroke.

**Why it happens:** `pointerInput(keys, block)` uses keys to decide whether to restart `block` on recomposition. If any key value changes, the block is restarted and any in-progress coroutine is cancelled.

**How to avoid:** Accept the behavior. Mid-drag state flips are physically implausible (the user finishes the drag faster than the remote can round-trip DECRESET). Document the edge case in Pitfall 5 itself. If a future smoke test shows this is actually observable, move `alternateScreenActive` and `mouseReportingState` from `pointerInput` keys to `StateFlow.value` reads inside the loop body (so the loop doesn't restart on flip, but the body re-checks gates on each event).

**Warning signs:** User reports "sometimes scrolling stops partway through a stroke, especially on laggy connections." Add Timber log on `pointerInput` block entry/exit to detect restart frequency.

**Recommended planner action:** Start with keys as specified. Revisit if smoke test shows restart-during-drag is observable.

### Pitfall 6: Switching between bridges mid-session carries over `accumulatedDy`

**What goes wrong:** User switches from Bridge A (vim on alt-screen) to Bridge B (bash on main-screen) via the UI. If `accumulatedDy` were held outside the `pointerInput` coroutine (e.g., in a `remember { mutableStateOf(0f) }`), switching bridges would keep the accumulator from the previous bridge — leaking state across sessions.

**Why it happens:** Compose `remember` survives recomposition unless keys change.

**How to avoid:** Keep `accumulatedDy` as a `var` INSIDE the `awaitEachGesture` coroutine scope (research recommendation). Each new down event initializes it to `0f`. No state leakage possible.

**Warning signs:** First scroll after bridge switch emits a spurious event; smoke test Row "switch between two active SSH bridges" fails.

**Recommended planner action:** `var accumulatedDy = 0f` inside `awaitEachGesture`. The `pointerInput` key `bridge` ensures the coroutine restarts on bridge switch anyway.

### Pitfall 7: Horizontal drag still produces small vertical dy — inadvertent wheel emission

**What goes wrong:** User performs a clearly horizontal swipe (e.g., in vim with split windows, dragging a pane divider). The gesture still produces some `positionChange().y` component due to natural hand jitter; if the drag is long enough, accumulated vertical dy may exceed `cellHeightPx` and emit a spurious wheel event.

**Why it happens:** Touch input is noisy. A "horizontal" swipe may have 10-20px of vertical drift over a 200px horizontal stroke.

**How to avoid:** Add orientation lock at gesture start. Compare `|totalDx|` vs `|totalDy|` after slop is crossed; if `|totalDx| > |totalDy| * 2`, treat the gesture as horizontal and skip wheel emission for its duration. Mirror `detectVerticalDragGestures`'s orientation-lock semantics manually:
```kotlin
var orientationLocked: Orientation? = null
// ... after slop crossed:
if (orientationLocked == null) {
    orientationLocked = if (abs(totalDx) > abs(totalDy)) Orientation.Horizontal else Orientation.Vertical
}
if (orientationLocked == Orientation.Horizontal) return@awaitEachGesture
```

Alternatively, rely on termlib's native scroll-vs-HandleDrag classification (which also uses slop + orientation). If we only consume vertical drag beyond slop, horizontal drag falls through to termlib and termlib's `HandleDrag` or `Selection` takes over — matching user expectation.

**Warning signs:** Horizontal swipe in vim emits an unwanted scroll event. Observe in smoke test Row 8 ("horizontal swipe in vim — should NOT forward as wheel").

**Recommended planner action:** Add orientation lock. Test explicitly in smoke matrix.

### Pitfall 8: `TerminalBridge.sendMouseWheel` called with stale `alternateScreenActive` (race)

**What goes wrong:** The Compose drag loop reads `alternateScreenActive.value` when deciding whether to enter the loop body. Between that read and the `sendMouseWheel` call, the remote could DECRESET 1049, flipping `_alternateScreenActive` to `false`. The bridge method re-reads the flag and correctly no-ops — but the drag loop continues accumulating dy and calling `sendMouseWheel` for the remainder of the drag, all no-op.

**Why it happens:** `StateFlow` reads are individually atomic, but the check-act pattern is not. This is the canonical race in any gated writer.

**How to avoid:** `sendMouseWheel` re-reads both gates at call time (D-10). Compose loop's gate check is "best effort" — it short-circuits work when obviously disabled but can't be race-free. The bridge is the authoritative gate. No behavioral bug, just wasted work on edge case.

**Warning signs:** Timber log shows `sendMouseWheel ... altScreen=false` emissions (bridge rejected) after a mid-drag DECRESET. No user-visible bug.

**Recommended planner action:** No code change needed — the two-layer gating is correct by design. Document in the bridge method's KDoc that the gate is evaluated at call time.

## Code Examples

### Example 1: `AltScreenParser` body (structural mirror of `MouseSequenceParser`)

See `Pattern 1` above. The structural mirror is so direct that the planner can copy `MouseSequenceParser.kt` file-to-file and mechanically transform:
- `legacyActive / sgrActive` → `mode1049 / mode1047 / mode47`
- `lastEmitted: MouseReportingState` → `lastEmitted: Boolean`
- `onStateChange: (MouseReportingState) -> Unit` → `onStateChange: (Boolean) -> Unit`
- `MouseEncodingFormat.X11_NORMAL / SGR_EXTENDED` branches in `emitCurrentState` → single OR-fold `mode1049 || mode1047 || mode47`
- `applyDecset/applyDecreset` mode-value `when` branches: `1000, 1002, 1003 / 1006` → `1049 / 1047 / 47`

Everything else (Phase enum, paramBuffer, parseParams, isParamByte, isFinalByte constants, public `parse(buffer, offset, length)` signature) stays byte-identical.

### Example 2: Wheel byte encodings (verified against xterm spec + CONTEXT.md §specifics)

| Direction | Coords (row, col) | Encoding | Bytes (hex) | ASCII / notation |
|-----------|-------------------|----------|-------------|------------------|
| WHEEL_DOWN | (10, 5) | SGR_EXTENDED | `1B 5B 3C 36 35 3B 35 3B 31 30 4D` | `ESC [ < 6 5 ; 5 ; 1 0 M` |
| WHEEL_UP | (10, 5) | SGR_EXTENDED | `1B 5B 3C 36 34 3B 35 3B 31 30 4D` | `ESC [ < 6 4 ; 5 ; 1 0 M` |
| WHEEL_UP | (1, 1) | SGR_EXTENDED | `1B 5B 3C 36 34 3B 31 3B 31 4D` | `ESC [ < 6 4 ; 1 ; 1 M` |
| WHEEL_DOWN | (10, 5) | X11_NORMAL | `1B 5B 4D 61 25 2A` | `ESC [ M <65+32=97=0x61> <5+32=37=0x25> <10+32=42=0x2A>` |
| WHEEL_UP | (10, 5) | X11_NORMAL | `1B 5B 4D 60 25 2A` | `ESC [ M <64+32=96=0x60> <5+32> <10+32>` |
| WHEEL_DOWN | (300, 300) | X11_NORMAL | `1B 5B 4D 61 DF DF` | X11 clamps both coords to 223; 223+32=255=0xDF |
| WHEEL_DOWN | (300, 300) | SGR_EXTENDED | `1B 5B 3C 36 35 3B 33 30 30 3B 33 30 30 4D` | `ESC [ < 6 5 ; 3 0 0 ; 3 0 0 M` (no clamp in SGR) |
| Any wheel | (any) | state=Disabled | `null` | gate rejection — caller must handle null |

Bytes verified against [CITED: xterm ctlseqs §Mouse Tracking] confirming:
- Wheel UP `Cb = 64` (button 4 + 64 offset); wheel DOWN `Cb = 65` (button 5 + 64 offset)
- X11 NORMAL: `ESC [ M <Cb+32> <Cx+32> <Cy+32>`, coords clamp 1-223
- SGR EXTENDED: `ESC [ < Cb ; Cx ; Cy M` — terminator `M` only, NO `m` release counterpart
- "Release events for the wheel buttons are not reported" [CITED: xterm ctlseqs]

### Example 3: `encodeWheelEvent` implementation

```kotlin
// Source: extension of app/src/main/java/org/connectbot/service/MouseEventEncoder.kt
// Matches the encodeClickPair(row, col, state) null-gate contract exactly.

enum class MouseButton(val code: Int) {
    LEFT(0),
    WHEEL_UP(64),    // NEW
    WHEEL_DOWN(65)   // NEW
}

fun encodeWheelEvent(
    direction: MouseButton,
    row: Int,
    col: Int,
    state: MouseReportingState
): ByteArray? {
    require(direction == MouseButton.WHEEL_UP || direction == MouseButton.WHEEL_DOWN) {
        "encodeWheelEvent requires WHEEL_UP or WHEEL_DOWN, got $direction"
    }
    if (state !is MouseReportingState.Enabled) return null
    // Wheel events are press-only per xterm spec — no release byte emitted.
    return MouseEventEncoder.encodeClick(
        direction, row, col, MouseEventType.PRESS, state.encoding
    )
}
```

**Implementation note:** The existing `MouseEventEncoder.encodeClick` dispatch already works for wheels:
- `encodeX11` takes `button.code` directly; wheel buttons map to `Cb = 64 / 65` as expected. Current X11 code only overrides `Cb` with `X11_RELEASE_BUTTON (3)` when `eventType == RELEASE` — we never call with RELEASE for wheels, so no branch change needed.
- `encodeSgr` uses `${button.code}` in the template — already parameterized. No change needed.
- Coordinate clamp in X11 continues to apply; SGR coords remain unclamped.

**Only one tweak is required** to the existing encoder: the `MouseButton` enum gets two new entries. Everything else is already generalized.

### Example 4: Scroll `pointerInput` body (raw `awaitEachGesture` recommendation)

```kotlin
// Source: composed from Phase 3 tap loop + xterm wheel protocol + TerminalCellMetrics
// To be placed as a sibling .pointerInput(...) on the outer Box in
// app/src/main/java/org/connectbot/ui/screens/console/ConsoleScreen.kt
// AFTER or BEFORE the existing Phase 3 tap .pointerInput(...) (ordering does not affect correctness).

.pointerInput(bridge, mouseReportingState, alternateScreenActive, fontSize) {
    val state = mouseReportingState
    val altScreen = alternateScreenActive
    if (state !is MouseReportingState.Enabled || !altScreen) {
        return@pointerInput
    }
    val metrics = computeCellMetrics(fontResult.typeface, fontSize, density)
    val cellHeightPx = metrics.cellHeightPx
    if (cellHeightPx <= 0f) return@pointerInput  // Pitfall 4 guard
    val dims = bridge.terminalEmulator.dimensions

    awaitEachGesture {
        val down = awaitFirstDown(
            requireUnconsumed = false,
            pass = PointerEventPass.Initial
        )
        down.consume()

        var accumulatedDy = 0f
        var orientationLocked: Orientation? = null
        var totalDx = 0f
        var totalDy = 0f

        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break

            val delta = change.positionChange()
            totalDx += delta.x
            totalDy += delta.y

            // Orientation lock after slop crossed
            if (orientationLocked == null) {
                if (kotlin.math.abs(totalDx) > viewConfiguration.touchSlop ||
                    kotlin.math.abs(totalDy) > viewConfiguration.touchSlop) {
                    orientationLocked = if (kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy)) {
                        Orientation.Horizontal
                    } else {
                        Orientation.Vertical
                    }
                }
            }
            if (orientationLocked != Orientation.Vertical) {
                change.consume()
                continue
            }

            accumulatedDy += delta.y

            while (accumulatedDy >= cellHeightPx) {
                val (row, col) = pixelToCell(
                    change.position.x, change.position.y,
                    metrics, dims.rows, dims.columns
                )
                bridge.sendMouseWheel(WheelDirection.UP, row, col)
                accumulatedDy -= cellHeightPx
            }
            while (accumulatedDy <= -cellHeightPx) {
                val (row, col) = pixelToCell(
                    change.position.x, change.position.y,
                    metrics, dims.rows, dims.columns
                )
                bridge.sendMouseWheel(WheelDirection.DOWN, row, col)
                accumulatedDy += cellHeightPx
            }
            change.consume()
        }
    }
}
```

**Notes:**
- Use `PointerEventPass.Initial` to pre-empt termlib's `awaitFirstDown(requireUnconsumed = true)`. Matches Phase 3 tap loop's Initial-pass strategy.
- `change.positionChange()` returns per-event delta; accumulate across loop iterations.
- Orientation lock prevents horizontal drag from producing wheel events (Pitfall 7).
- Early-return guard if `cellHeightPx <= 0f` (Pitfall 4).
- `accumulatedDy` is gesture-scoped `var` (Pitfall 6).
- Same pointer id (`down.id`) is tracked — multi-finger gestures do not pollute the accumulator.

### Example 5: `TerminalBridge.sendMouseWheel` (mirrors `sendMouseClick` at line 541)

```kotlin
// Source: mirror of app/src/main/java/org/connectbot/service/TerminalBridge.kt:541-548

/**
 * Send a mouse wheel event ([direction]) at the given 1-based [row]/[col] to the
 * remote application, using the encoding currently enabled via DECSET. No-op
 * when EITHER mouse reporting is disabled OR the terminal is on the main screen.
 *
 * Wheel events are press-only (no release) per xterm convention. See Phase 4
 * RESEARCH.md §Wheel Event Encoding.
 */
fun sendMouseWheel(direction: WheelDirection, row: Int, col: Int) {
    val state = _mouseReportingState.value
    val altScreen = _alternateScreenActive.value
    Timber.d(
        "sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s",
        direction, row, col, state::class.simpleName, altScreen
    )
    if (!altScreen) return
    val button = when (direction) {
        WheelDirection.UP -> MouseButton.WHEEL_UP
        WheelDirection.DOWN -> MouseButton.WHEEL_DOWN
    }
    val bytes = encodeWheelEvent(button, row, col, state) ?: return
    transportOperations.trySend(
        TransportOperation.WriteData(bytes)
    )
}
```

## State of the Art

| Old Approach | Current Approach | When Changed | Impact |
|--------------|------------------|--------------|--------|
| UTF-8 mouse encoding (DECSET 1005) | SGR 1006 | xterm patch 277 (2012); 1005 deprecated | Phase 4 does not implement 1005 — out of scope (Phase 2 already decided) |
| `xterm2` terminfo with `cup`/`cud` arrow-key fallback for wheel | SGR 1006 / X11 1000 with `Cb = 64 / 65` | xterm patch 88+ | Phase 4 uses direct wheel encoding, NOT arrow-key emulation. tmux's `set -g mouse on` instructs tmux to emit DECSET 1000+1006 and interpret the wheel bytes directly. |
| Single alternate-screen mode (47) | Three independent modes (47, 1047, 1049) | xterm patch 88+ | Modern apps (vim 8+, tmux 2.0+, less 500+) emit 1049 exclusively. Phase 4 tracks all three via OR-fold for robustness. |
| No scrollback in app-layer | termlib internal `GestureType.Scroll` + `Animatable<Float>` | termlib 0.0.x (all versions) | MOUSE-06 works "for free" on main-screen when our sibling pointerInput does not interfere. |

**Deprecated/outdated:** None relevant. The xterm mouse spec is stable for our target encodings; the alternate-screen DECSET modes are stable.

## Assumptions Log

| # | Claim | Section | Risk if Wrong |
|---|-------|---------|---------------|
| A1 | Multiple `pointerInput` modifiers on the same Box dispatch pointer events to all of them independently, regardless of consume state | Pattern 2, Example 4 | [CITED: developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures] confirms explicitly. LOW risk. |
| A2 | termlib's inner `awaitFirstDown` uses `requireUnconsumed = true` (default), so consuming the down on Initial pass suppresses termlib's gesture dispatch | Pattern 2, Pitfall 1 | Phase 3 RESEARCH.md Assumption A1 already flagged this. Phase 3 smoke test has NOT completed yet (per STATE.md). MEDIUM risk — Phase 4 depends on same assumption being true. |
| A3 | Main-screen bash scrollback via termlib's `GestureType.Scroll` still works when a sibling scroll `pointerInput` is installed but early-returns | Pitfall 1 | Bytecode confirms termlib's scroll logic is self-contained in its own `awaitEachGesture`. If our sibling `pointerInput` does NOT consume (because we early-return), termlib should see unconsumed events and act normally. MEDIUM-HIGH confidence; requires on-device verification. |
| A4 | tmux, vim, nano, less accept wheel events in both X11 NORMAL and SGR EXTENDED encodings | §State of the Art, §Code Examples | Target apps are all modern; xterm wheel encoding is universal. HIGH confidence. |
| A5 | Mid-gesture StateFlow changes (alternateScreenActive flipping) cause `pointerInput` to restart, cancelling the in-flight coroutine | Pitfall 5 | Standard Compose behavior — `pointerInput(keys, block)` restarts `block` when any key changes. HIGH confidence. |
| A6 | `cellHeightPx == 0f` is impossible in practice because Phase 1 bundles MesloLGS NF as an asset loaded synchronously | Pitfall 4 | [ASSUMED] — the Google flavor may use downloadable fonts (Google Fonts API) which load async. Add defensive guard regardless; cheap. LOW practical risk with guard. |
| A7 | DECRESET of one alt-screen mode (1049/1047/47) does NOT implicitly reset the others | §Alternate-Screen Detection, §Example 1 | [CITED: xterm ctlseqs §DECSET — each mode's DECSET/DECRESET toggles its own flag independently]. HIGH confidence via spec; the OR-fold in AltScreenParser is robust either way. |
| A8 | tmux with `set -g mouse on` AND inside a full-screen alt-screen app (like vim running inside tmux) emits wheel events in the same encoding negotiated via DECSET 1000/1006 | §State of the Art, §Phase Requirements → Test Map | [CITED: GitHub tmux#3705 discussion + tmux 3.2+ `allow-passthrough`/`prevent-scroll-for-fullscreen-alternate-buffer` options confirm tmux forwards wheel to the inner alt-screen app when configured]. Default behavior in tmux 3.3+: scroll enters copy-mode on main screen, forwards to app on alt-screen. HIGH confidence for tmux default; one smoke-test row confirms. |

**Risk prioritization:** A2 and A3 are the only assumptions that could materially invalidate the design. Both are MEDIUM risk and both are addressed by smoke-test rows in the Phase 4 manual matrix. Everything else is HIGH-confidence citation-backed.

## Open Questions (RESOLVED)

1. **Should the scroll `pointerInput` consume on Initial pass (pre-empting termlib) or Main pass (letting termlib act first)?**
   - What we know: Phase 3 tap loop uses Initial pass when reporting is Enabled, so termlib's `requireUnconsumed = true` `awaitFirstDown` skips. This is a proven pattern.
   - What's unclear: If scroll loop also uses Initial pass, both tap and scroll consume the down event. Does this double-consume cause any observable issue? Probably not (`consume()` is idempotent per Compose docs), but smoke-test needs to verify.
   - Recommendation: Use Initial pass for symmetry with Phase 3. Add a smoke-test assertion that consuming twice does not cause a ClassCastException or similar.
   - **RESOLVED:** Plan 04-03 Task 2 uses `PointerEventPass.Initial` when both gates pass (mirrors Phase 3 tap loop pattern; on-device smoke matrix Row 1 verifies MOUSE-06 is not regressed).
   - **REVISED POST-IMPLEMENTATION (2026-04-21):** Use Initial pass for observation but do NOT consume. Consuming on Initial makes `isConsumed = true`, which causes termlib's `awaitPositionChangeOrCancellation` to return `null`, breaking its gesture classifier and reintroducing the selection magnifier on every drag. See 04-CONTEXT.md D-04 and D-13 revisions.

2. **Should `encodeWheelEvent` accept a `WheelDirection` parameter (UI-friendly) or a `MouseButton` parameter (internal)?**
   - What we know: CONTEXT.md D-07 says `encodeWheelEvent(direction: MouseButton, row, col, state)` takes `MouseButton` with a runtime `require(direction in {WHEEL_UP, WHEEL_DOWN})`. D-10 says `sendMouseWheel(direction: WheelDirection, ...)` takes `WheelDirection`.
   - What's unclear: The UI → bridge path uses `WheelDirection`; the bridge → encoder path needs conversion. Is the indirection worth it?
   - Recommendation: YES — keep `WheelDirection` at the UI↔bridge boundary, convert to `MouseButton` inside `sendMouseWheel`. Insulates UI from encoder internals; type-safe at each boundary.
   - **RESOLVED:** Plan 04-02 creates a separate `WheelDirection` enum in `app/src/main/java/org/connectbot/service/WheelDirection.kt`; `MouseButton.WHEEL_UP/WHEEL_DOWN` remain as internal implementation-layer encoding details.

3. **Should the scroll loop use `down.id` pointer tracking (recommended in Example 4) or the first change in each event (simpler)?**
   - What we know: Multi-finger gestures (pinch-zoom, two-finger scroll) are handled by termlib's `Zoom` gesture type. If we don't track `down.id`, a second finger arriving mid-drag might be selected for `positionChange()`.
   - What's unclear: How often does this happen in practice? User probably doesn't add a second finger mid-scroll.
   - Recommendation: Track `down.id`. Cost is one line of code; robustness is significant.
   - **RESOLVED:** Plan 04-03 Task 2 code uses `down.id` for the inner `awaitPointerEvent` loop; falls out of the loop when that specific pointer lifts (line ~534 of the pasted action code).

4. **Should orientation lock use `viewConfiguration.touchSlop` or a larger threshold?**
   - What we know: `viewConfiguration.touchSlop` is typically 8dp on Android. After 8dp drag, orientation is locked.
   - What's unclear: Is 8dp enough for reliable orientation classification on small phone screens?
   - Recommendation: Start with `viewConfiguration.touchSlop`. Revisit in smoke test if horizontal drags trigger false positives.
   - **RESOLVED:** Plan 04-03 Task 2 uses `viewConfiguration.touchSlop`.

5. **Does termlib's internal Scroll gesture work on the MAIN screen regardless of whether our sibling pointerInput is present?**
   - What we know: Bytecode confirms termlib has its own scroll gesture handler. Empirical Phase 3 validation shows termlib's handler coexists with our Phase 3 tap loop.
   - What's unclear: Whether adding a SECOND sibling `pointerInput` alters the pointer-dispatch graph in any way that breaks termlib's inner handler.
   - Recommendation: On-device smoke test. Row MUST be "main-screen bash, vertical swipe, observe scrollback". This is Pitfall 1 in one sentence.
   - **RESOLVED pending on-device confirmation:** Plan 04-04 Row 1 is the decisive smoke test; Plan 04-03 Task 2's early-return when gates fail leaves termlib's gesture loop unchallenged (no consume, no installed pointerInput path taken).
   - **REVISED POST-IMPLEMENTATION (2026-04-21):** On-device validation uncovered an upstream termlib 0.0.29 bug where the gesture classifier used a per-frame slop check (`dragAmount.getDistanceSquared() > touchSlopSquared`) that failed for slow drags — each frame's delta was under slop but cumulative motion wasn't, so termlib's `longPressJob` always won the 500ms race and fired the selection magnifier. Upstream fixed this in `c317301810` (shipped in 0.0.32) by switching to a `panAccumulator` cumulative-distance check. Fix landed here by bumping `termlib 0.0.29 → 0.0.34` in `gradle/libs.versions.toml`. See 04-CONTEXT.md D-14 for the version pin.

## Environment Availability

| Dependency | Required By | Available | Version | Fallback |
|------------|------------|-----------|---------|----------|
| JDK 17 | gradle build | ✓ (user-local) | 17.0.18 | — |
| Android SDK 36 | compileSdk | ✓ | 36 | — |
| Compose BOM 2026.03.01 | pointerInput, awaitEachGesture | ✓ (pinned) | 2026.03.01 | — |
| termlib 0.0.29 | Terminal composable + GestureType.Scroll | ✓ (cached) | 0.0.29 | — |
| JUnit + AssertJ | unit tests | ✓ | 4.13.2 / 3.27.7 | — |
| Mockito + mockito-kotlin | bridge tests (optional) | ✓ | 5.23.0 / 6.3.0 | — |
| Physical Android device + Linux SSH host + tmux/vim/nano/less | manual smoke test | ✗ (human-driver prereq) | — | Document in Phase 4 smoke matrix; human runs Task 4 |

**Missing dependencies with no fallback:** None for code. Manual smoke test requires physical Android device + remote tmux/vim/nano/less.

**Missing dependencies with fallback:** None.

## Validation Architecture

### Test Framework

| Property | Value |
|----------|-------|
| Framework | JUnit 4.13.2 + AssertJ 3.27.7 + Mockito 5.23.0/mockito-kotlin 6.3.0 (Robolectric 4.16.1 available but unneeded for Phase 4 unit tests) |
| Config file | `app/build.gradle.kts` (test deps — already provisioned) |
| Quick run command | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.AltScreenParserTest" --tests "org.connectbot.service.MouseEventEncoderTest" --tests "org.connectbot.service.TerminalBridgeSendMouseWheelTest"` |
| Full suite command | `./gradlew :app:testOssDebugUnitTest` |

### Phase Requirements → Test Map

| Req ID | Behavior | Test Type | Automated Command | File Exists? |
|--------|----------|-----------|-------------------|-------------|
| MOUSE-02 | Wheel byte encoding correct for both encodings and both directions | unit (encoder) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.MouseEventEncoderTest"` | ❌ Wave 0 (extend existing) |
| MOUSE-02 | X11 coord clamp at 223 for wheel events | unit (encoder edge case) | same file as above | ❌ Wave 0 |
| MOUSE-02 | encodeWheelEvent returns null when state is Disabled | unit | same file as above | ❌ Wave 0 |
| MOUSE-02 | `sendMouseWheel` emits one WriteData when BOTH gates pass | unit (bridge + fake transport) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.TerminalBridgeSendMouseWheelTest"` | ❌ Wave 0 — NEW file |
| MOUSE-02 | `sendMouseWheel` emits nothing when reporting is Disabled | unit | same file as above | ❌ Wave 0 |
| MOUSE-02 | `sendMouseWheel` emits nothing when alternateScreenActive is false | unit | same file as above | ❌ Wave 0 |
| MOUSE-02 | Natural scroll direction: dragAmount.y > 0 → WHEEL_UP; < 0 → WHEEL_DOWN | unit (ConsoleScreen logic extracted) OR instrumented | — (planner decides — extracting the accumulator logic into a pure-JVM function is ideal) | ❌ Wave 0 |
| MOUSE-05 | DECSET 1049 → alternateScreenActive = true | unit (parser) | `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.AltScreenParserTest"` | ❌ Wave 0 — NEW file |
| MOUSE-05 | DECSET 1047 → alternateScreenActive = true | unit | same file | ❌ Wave 0 |
| MOUSE-05 | DECSET 47 → alternateScreenActive = true | unit | same file | ❌ Wave 0 |
| MOUSE-05 | DECRESET of one mode with others still set keeps alternateScreenActive = true | unit (OR-fold) | same file | ❌ Wave 0 |
| MOUSE-05 | DECRESET of all modes → alternateScreenActive = false | unit | same file | ❌ Wave 0 |
| MOUSE-05 | Sequence split across parse() calls resolves correctly | unit (cross-call state machine) | same file | ❌ Wave 0 |
| MOUSE-05 | Unrelated DECSET (e.g., cursor visibility 25) does NOT flip alternateScreenActive | unit | same file | ❌ Wave 0 |
| MOUSE-05 | Mixed DECSET with irrelevant params (e.g., `1049;25h`) correctly handles | unit | same file | ❌ Wave 0 |
| MOUSE-05 | Relay forwards bytes to terminalEmulator.writeInput BYTE-IDENTICALLY (no mutation by AltScreenParser) | unit (Relay or integration with fake emulator) | planner chooses — could add to AltScreenParserTest | ❌ Wave 0 |
| MOUSE-05, MOUSE-02, MOUSE-06 | End-to-end: tmux/vim/nano/less behavior, main-screen scrollback, state-flip, gate correctness | **manual smoke (no automation)** | Execute `app/src/test/manual/phase-04-mouse-scroll-smoke.md` on physical device | ❌ Wave 0 — NEW file |
| MOUSE-06 | Main-screen bash: vertical swipe triggers termlib scrollback (NO sendMouseWheel emission) | manual smoke + logcat grep | smoke matrix Row "main-screen bash scrollback" | ❌ Wave 0 |

### Sampling Rate

- **Per task commit:** `./gradlew :app:testOssDebugUnitTest --tests "org.connectbot.service.*"` (all service-package tests — ~30-40 tests total across Phases 2+3+4; ~10-15 s warm daemon)
- **Per plan merge:** `./gradlew :app:testOssDebugUnitTest :app:spotlessCheck`
- **Per wave merge:** `./gradlew :app:testOssDebugUnitTest :app:spotlessCheck :app:assembleOssDebug` (verifies APK packages cleanly)
- **Phase gate:** Full suite green + manual smoke matrix executed and all rows ✅ PASS

### Wave 0 Gaps

- [ ] `app/src/main/java/org/connectbot/service/AltScreenParser.kt` — NEW file
- [ ] `app/src/test/java/org/connectbot/service/AltScreenParserTest.kt` — NEW file; ~15-18 tests mirroring MouseSequenceParserTest structure
- [ ] `app/src/main/java/org/connectbot/service/WheelDirection.kt` — NEW file (or co-located inside MouseEventEncoder.kt — planner picks)
- [ ] `app/src/test/java/org/connectbot/service/MouseEventEncoderTest.kt` — EXTEND with wheel test cases (~8-10 new tests)
- [ ] `app/src/test/java/org/connectbot/service/TerminalBridgeSendMouseWheelTest.kt` — NEW; 6-8 tests covering both-gates-pass, each gate failing independently, Disabled state, alt-screen toggle, direction → button mapping
- [ ] `app/src/test/manual/phase-04-mouse-scroll-smoke.md` — NEW; 9-10 rows covering tmux wheel scroll, vim wheel scroll, nano wheel scroll, less wheel scroll, main-screen bash scrollback (MOUSE-06), gate flip (vim → bash), horizontal drag no-op, fast fling, mouse reporting without alt-screen (edge case — should NOT forward), mid-session alt-screen enter/exit

### Manual Test Matrix (draft — planner finalizes in Plan 04-04)

| # | Test | Setup | Action | Expected | Logcat Expected | Maps to |
|---|------|-------|--------|----------|-----------------|---------|
| 1 | **MOUSE-05 vim scroll** | SSH in; `vim /etc/issue`; `:set mouse=a` | Swipe up in buffer | Cursor moves down (content follows finger); `sendMouseWheel dir=DOWN` in log | ≥ 1 `sendMouseWheel` log | MOUSE-02, MOUSE-05 |
| 2 | **MOUSE-05 tmux scroll** | SSH in; `tmux`; `set -g mouse on`; `less /var/log/syslog` | Swipe up | less scrolls down (or tmux enters copy-mode, depending on tmux config) | ≥ 1 `sendMouseWheel` log | MOUSE-02, MOUSE-05 |
| 3 | **MOUSE-05 nano scroll** | SSH in; `nano -m /var/log/syslog` | Swipe up | nano page-scrolls down | ≥ 1 `sendMouseWheel` log | MOUSE-02, MOUSE-05 |
| 4 | **MOUSE-05 less scroll** | SSH in; `less /var/log/syslog` | Swipe up | less scrolls content down | ≥ 1 `sendMouseWheel` log | MOUSE-02, MOUSE-05 |
| 5 | **MOUSE-06 main-screen scrollback** (Pitfall 1 key row) | SSH in; stay at bash prompt; fill screen with `ls -la /usr/bin`; wait | Swipe up | Termlib's scrollback panel appears; NO `sendMouseWheel` log; no garbage bytes in shell | NO `sendMouseWheel` log | MOUSE-06 |
| 6 | **Edge: mouse reporting without alt-screen** | SSH in; `printf '\e[?1000h\e[?1006h'` at bash; stay at bash prompt | Swipe up | Should NOT forward wheel; termlib scrollback OR no-op (gate blocks on alt-screen) | NO `sendMouseWheel` log with state=Enabled | D-13 gate correctness |
| 7 | **State flip mid-session: vim ↔ bash** | SSH in; `vim`, swipe, verify wheel events; `:q!`; swipe in bash | vim: `sendMouseWheel` log; bash: termlib scrollback, no log | log both states observed | state-flip correctness |
| 8 | **Horizontal swipe in vim** | In vim from Row 1 | Swipe HORIZONTAL across screen | Should NOT forward as wheel (orientation lock); vim either does nothing or interprets cursor column move via standard mouse | NO `sendMouseWheel` log OR only zero events | Pitfall 7 |
| 9 | **Fast fling in tmux** | In tmux from Row 2 | Rapid fling swipe | Multiple wheel events emitted; no dropped events; app responds predictably | Many `sendMouseWheel` logs; no exceptions in logcat | accumulator stability |
| 10 | **Natural scroll direction** | In vim from Row 1 | Swipe down (finger moves down), observe content | Content scrolls UP — i.e., cursor moves toward earlier lines (NATURAL scroll) | `sendMouseWheel dir=UP` logs | MOUSE-02 natural direction |

## Security Domain

### Applicable ASVS Categories

| ASVS Category | Applies | Standard Control |
|---------------|---------|-----------------|
| V2 Authentication | no | — (no auth changes) |
| V3 Session Management | no | — |
| V4 Access Control | no | — |
| V5 Input Validation | yes (mild) | `MouseButton` enum + coord clamping in encoder (inherited from Phase 3); `require(direction == WHEEL_UP || WHEEL_DOWN)` runtime check in `encodeWheelEvent` prevents malformed calls from mid-layer bugs. |
| V6 Cryptography | no | — (transport encryption handled by SSH layer, untouched) |
| V7 Data Protection | no | — (no new persisted state) |
| V9 Communication | no | — (reuses existing transport write path) |
| V12 Files | no | — |

### Known Threat Patterns for Android Kotlin + Compose + SSH transport

| Pattern | STRIDE | Standard Mitigation |
|---------|--------|---------------------|
| Infinite loop from `cellHeightPx == 0f` causing denial of service | Denial of Service | Explicit `if (cellHeightPx <= 0f) return@pointerInput` guard (Pitfall 4) |
| Spurious wheel emission from drift on horizontal drag | Tampering (minor — not user-hostile) | Orientation lock after slop crossed (Pitfall 7) |
| Wheel event flood from malicious touch injection (hypothetical) | DoS | Transport channel is `Channel.UNLIMITED` but downstream transport has its own backpressure; wheel rate is bounded by user's physical drag speed × (1 event / cellHeightPx); effectively capped at ~120 events/sec on realistic devices. No mitigation needed. |
| Byte-injection via untrusted (row, col) from mid-layer | Tampering | Row/col computed from LOCAL Compose `Offset` — no remote-controlled input reaches encoder. Encoder's `coerceIn` for X11 defends against any accidental overflow. |

No cryptographic, authentication, or sensitive-data paths are touched. Phase 4 is a pure forwarding enhancement.

## Sources

### Primary (HIGH confidence)

- **xterm Control Sequences** — https://invisible-island.net/xterm/ctlseqs/ctlseqs.html §"Mouse Tracking" (wheel button codes + press-only semantics) and §"DEC Private Mode Set (DECSET)" (modes 47 / 1047 / 1049). WebFetched 2026-04-21. Wheel Cb values + release-event absence corroborated by xtermjs docs.
- **termlib 0.0.29 bytecode** — decompiled via `javap -c -p` from `~/.gradle/caches/.../termlib-0.0.29.aar/classes.jar`:
  - `TerminalEmulator.class` / `TerminalEmulatorImpl.class` confirmed to have NO public `isAlternateScreen` property (DECSET parsing is the only app-layer path).
  - `GestureType.class` enumeration: `Undetermined / Scroll / Selection / Zoom / HandleDrag`.
  - `TerminalKt$TerminalWithAccessibility$18$8$1$1$1.class` gesture handler bytecode — Scroll branch uses `Animatable<Float> scrollOffset`, `maxScroll`, `TerminalScreenState.scrollBy(deltaRows)`; consumes PointerInputChange at bytecode offset 2002.
- **Phase 2 + 3 shipped code** — `MouseSequenceParser.kt`, `MouseEventEncoder.kt`, `TerminalCellMetrics.kt`, `TerminalBridge.kt`, `Relay.kt`, `ConsoleScreen.kt` — all verified via direct Read tool and grep.
- **Android Developers — Understand gestures** — https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures: multi-modifier pointer dispatch ("Consuming an event does not stop the event propagation to other composables"); Example: chained `.pointerInput(Unit) { detectTapGestures {...} }.pointerInput(Unit) { detectDragGestures {...} }`.
- **Compose Foundation docs — `detectVerticalDragGestures`** — https://composables.com/docs/androidx.compose.foundation/foundation/functions/detectVerticalDragGestures: auto-consume after slop crossed; orientation lock coordinates with `detectHorizontalDragGestures`.

### Secondary (MEDIUM confidence)

- **tmux mouse scroll behavior** — GitHub tmux/tmux#3705 + tmux 3.2+ option `prevent-scroll-for-fullscreen-alternate-buffer`; confirms tmux default passes wheel to alt-screen apps when `set -g mouse on`.
- **xtermjs — Mouse button encoding** — https://github.com/xtermjs/xterm.js: Cb = 64 (wheel up), Cb = 65 (wheel down), release events not reported for wheel.
- **ControlSequences.md (hterm)** — cross-reference for SGR 1006 format; confirmed CSI < Cb ; Cx ; Cy M press / m release with "release events for wheel buttons are not reported".

### Tertiary (LOW confidence — flagged for smoke test)

- **Assumption A3** — termlib's main-screen scrollback remains functional when a sibling early-returning `pointerInput` is installed. Bytecode analysis supports but does not prove; on-device smoke test is decisive.
- **Assumption A2** — Phase 3 Pitfall 1 strategy C still applies in Phase 4 context; waiting on Phase 3 smoke test completion (per STATE.md — human smoke not yet run).

## Metadata

**Confidence breakdown:**
- **Standard stack:** HIGH — all libraries in-tree, versions pinned, Phase 3 already exercises the same APIs.
- **Byte encoding:** HIGH — wheel byte layout verified against xterm spec + cross-referenced against xtermjs + hterm docs.
- **Alt-screen parser:** HIGH — mirrors Phase 2 parser byte-for-byte structurally; DECSET semantics verified against xterm spec.
- **Termlib surface:** HIGH — bytecode confirms absence of public alt-screen API and presence of `GestureType.Scroll` mechanism.
- **Compose pointer coexistence:** HIGH-MEDIUM — authoritative Android docs confirm multi-`pointerInput` coexistence; minor residual risk that `PointerEventPass.Initial` + consume on both tap loop and scroll loop has a subtle interaction that only on-device smoke would surface.
- **MOUSE-06 fall-through (Pitfall 1):** MEDIUM — bytecode strongly suggests it will work; smoke test is the decisive validation.
- **tmux / vim / nano / less behavior:** HIGH for wheel protocol; MEDIUM-HIGH for app-specific nuances (tmux copy-mode triggering, vim `set mouse=a` scroll semantics). Smoke matrix catches any surprises.
- **Test infrastructure:** HIGH — Phase 2+3 established the exact JUnit + AssertJ + Mockito pattern Phase 4 mirrors.

**Research date:** 2026-04-21

**Valid until:** 2026-05-21 (30 days) — xterm protocol is stable; termlib 0.0.29 is pinned; Compose BOM 2026.03.01 is pinned. Re-check only if any of these change OR if Phase 3 smoke test reveals that Strategy C pivot is required (in which case Phase 4 inherits the same pivot in its scroll `pointerInput`).

## Project Constraints (from CLAUDE.md)

- **Android platform:** minSdk 24, targetSdk 35, compileSdk 36 — all Phase 4 code must be API 24+ compatible. Compose APIs used (`pointerInput`, `awaitEachGesture`, `PointerEventPass`) are all available since Compose 1.0.
- **Kotlin:** 2.3.20 — use modern Kotlin idioms (sealed classes, data classes, `when` expressions).
- **JVM target:** 17 — stream APIs, records (not used), pattern matching available if needed.
- **Code style:** ktlint 1.8.0 via Spotless; `android_studio` config; max line length disabled. Run `./gradlew spotlessApply` before committing.
- **License headers:** Every new `.kt` file MUST include the Apache 2.0 header block (see `MouseSequenceParser.kt:1-16` for template).
- **Logging:** `Timber.d(...)` only — never `Log.*`. String templates: `Timber.d("sendMouseWheel dir=$direction ...")`.
- **Naming:** `PascalCase` classes / enums; `camelCase` functions / properties; `_camelCase` for backing MutableStateFlow; `SCREAMING_SNAKE_CASE` for companion constants.
- **Termlib is external and MUST NOT be modified** — hard constraint (PROJECT.md §Constraints). All Phase 4 code is app-layer only.
- **Always-on mouse events** — no settings toggle (PROJECT.md + REQUIREMENTS.md §Out of Scope). Gates are app-internal (mouse reporting state + alt-screen state), not user-configurable.
- **GSD workflow enforcement** — all Edit/Write changes MUST go through a GSD command per CLAUDE.md.

---

*Phase: 04-scroll-gesture-forwarding*
*Research completed: 2026-04-21*
