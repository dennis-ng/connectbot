# Phase 4: Scroll Gesture Forwarding - Discussion Log

> **Audit trail only.** Do not use as input to planning, research, or execution agents.
> Decisions are captured in `04-CONTEXT.md` — this log preserves the alternatives considered.

**Date:** 2026-04-21
**Phase:** 04-scroll-gesture-forwarding
**Mode:** `/gsd-discuss-phase 4 --auto` (Claude auto-selected the recommended option for every gray area)
**Areas discussed:** Alternate-Screen Detection, Scroll Gesture Interception, Drag-to-Wheel Sensitivity, Wheel Event Encoding, Transport Send Path, Natural Scroll Direction, Main-Screen Behavior

---

## Alternate-Screen Detection

**Question:** How does ConnectBot track whether the remote app is on the alternate screen buffer (vim/tmux/nano/less) vs the main buffer (bash prompt)?

| Option | Description | Selected |
|--------|-------------|----------|
| A. New `AltScreenParser` mirroring `MouseSequenceParser`, wired additively in `Relay`, exposed on `TerminalBridge` as `alternateScreenActive: StateFlow<Boolean>` | Separate pure-JVM parser; same state-machine shape as Phase 2; exposed through existing bridge pattern. Parses DECSET/DECRESET 1049, 1047, 47 — three-way OR-fold | ✓ |
| B. Extend `MouseSequenceParser` to also emit alt-screen state via a second callback | Fewer files; single parser walks the byte stream once. Mixes two unrelated concerns and complicates the Phase 2 commit boundary | |
| C. Query termlib (`TerminalEmulator.isAlternateScreen` or equivalent) | Would be cleanest if termlib exposed it. Decompiled `termlib-0.0.29.aar` → no such property on the public interface; not available | |
| D. Infer from mouse reporting mode (1002/1003 rarely used outside alt-screen apps) | Heuristic; wrong for tmux `set -g mouse on` on main-screen + for bash with `\e[?1000h` set in `.bashrc` | |

**User's choice (auto):** Option A — recommended default. Matches Phase 2 parser precedent, keeps commits focused, and termlib's missing alt-screen surface makes it the only realistic option.
**Notes:** Three alt-screen modes (47, 1047, 1049) OR-folded identical to Phase 2's legacy/SGR OR-fold. Parser must reset on Relay teardown; no cross-session carry-over.

---

## Scroll Gesture Interception

**Question:** Where in the Compose gesture tree do we intercept vertical scroll so termlib's internal `Scroll` GestureType still handles scrollback on the main screen?

| Option | Description | Selected |
|--------|-------------|----------|
| A. Sibling `pointerInput` modifier on the same outer Box that wraps `Terminal(...)`; install only when both gates pass, otherwise let Compose route events to termlib unchallenged | Two small focused loops (tap + scroll); gating by modifier composition rather than pass-order | ✓ |
| B. Fold scroll into the existing tap `awaitEachGesture` loop | Single loop is simpler to mount but tangles tap (classify as stationary) and scroll (classify as moved beyond slop) state machines | |
| C. Use `Modifier.scrollable` / `Modifier.verticalScroll` | High-level helpers are designed for container-scroll semantics, not gesture-to-event-stream translation | |

**User's choice (auto):** Option A — recommended default. Plan 03-02's outer Box is already the mount point; adding a sibling `pointerInput` is the smallest additive change. Gate by modifier composition, not pass-order, so termlib's Scroll GestureType sees every event when we don't want to intercept.
**Notes:** Planner picks `detectVerticalDragGestures` (high-level) vs raw `awaitPointerEventScope` (low-level). Flag as Pitfall 1 in RESEARCH.md: on-device verify that termlib's scrollback-scroll actually activates when our `pointerInput` is not installed.

---

## Drag-to-Wheel Sensitivity

**Question:** How does pixel drag distance map to wheel event ticks?

| Option | Description | Selected |
|--------|-------------|----------|
| A. One wheel event per `cellHeightPx` of accumulated vertical drag, using `TerminalCellMetrics.cellHeightPx` | Self-scaling across font sizes; natural 1-event-per-visual-row feel; matches vim / tmux / less expectations | ✓ |
| B. One wheel event per fixed N pixels (e.g., 40px) | Simpler constant but doesn't scale with font size — feels wrong at very small or very large fonts | |
| C. One wheel event per complete down→up gesture | Too coarse; a long drag would emit only one event | |
| D. Fling velocity → N decaying events over time | More "physical" feel but adds complexity (coroutine timer + decay math) and doesn't match xterm mouse protocol conventions | |

**User's choice (auto):** Option A — recommended default. Reuses Phase 3's existing cell-metrics helper, scales with font size, and gives ~1 tick per visual row of finger travel.
**Notes:** Accumulator state lives inside the `awaitPointerEventScope` coroutine for the duration of a single gesture; reset to 0 on each new down event. Row/col anchor is the pointer's current cell position at each emit.

---

## Wheel Event Encoding

**Question:** How do we extend `MouseEventEncoder` to emit WHEEL_UP / WHEEL_DOWN bytes in both X11 NORMAL and SGR EXTENDED?

| Option | Description | Selected |
|--------|-------------|----------|
| A. Extend `MouseButton` enum with `WHEEL_UP(64)` and `WHEEL_DOWN(65)`; add top-level `encodeWheelEvent(direction, row, col, state)` helper next to `encodeClickPair`; generalize `encodeSgr` to accept any `button.code` | Keeps one encoder file; wheel events reuse the CSI byte construction path; null-gate contract mirrors `encodeClickPair` | ✓ |
| B. Create a separate `MouseWheelEncoder.kt` with its own helper | Adds a second file with 80% duplicated byte-construction logic | |
| C. Route wheel through `MouseEventEncoder.encodeClick` with a hidden convention (e.g., PRESS-only for wheel buttons) | Implicit rule; easy to regress | |

**User's choice (auto):** Option A — recommended default. Single-file extension matches how `MouseSequenceParser` encapsulates all DECSET mouse parsing; wheel encoding is conceptually the same protocol, different button codes.
**Notes:** Wheel events are press-only (xterm convention). X11 NORMAL uses terminator `M` only with Cb = 64/65 (+32 offset); SGR EXTENDED uses terminator `M` only with Cb = 64/65 (no offset). Byte-exact fixtures specified in 04-CONTEXT.md §Specific Ideas.

---

## Transport Send Path

**Question:** What's the shape of the bridge-level API the UI calls when the scroll pointerInput accumulates one wheel tick?

| Option | Description | Selected |
|--------|-------------|----------|
| A. `TerminalBridge.sendMouseWheel(direction: WheelDirection, row: Int, col: Int)` mirroring `sendMouseClick`; internally gates on both `mouseReportingState` AND `alternateScreenActive`; emits `Timber.d(...)` log for smoke-test observability | Symmetric with Phase 3 `sendMouseClick`; testable with a fake `transportOperations` channel; log format extends the Phase 3 manual-smoke grep filter | ✓ |
| B. Expose encoder + transport channel directly to UI layer | Leaks service-layer internals into Compose; breaks the testable bridge boundary | |
| C. Hardwire gate into UI (ConsoleScreen checks the flow then calls `encodeWheelEvent` then `transportOperations.trySend`) | Moves gate logic into UI where it's invisible to service-layer unit tests | |

**User's choice (auto):** Option A — recommended default. Single method, single responsibility, testable in isolation, observability pattern extends Phase 3's smoke matrix.
**Notes:** `WheelDirection` is a new public enum (`UP`, `DOWN`) in the service layer so UI callers don't need to know `MouseButton` internals. Log format: `Timber.d("sendMouseWheel dir=%s row=%d col=%d state=%s altScreen=%s", ...)`.

---

## Natural Scroll Direction

**Question:** How does swipe direction map to wheel event direction to satisfy MOUSE-02's "content follows finger" requirement?

| Option | Description | Selected |
|--------|-------------|----------|
| A. Swipe up (finger moves upward / Compose dragAmount.y negative) → emit `WHEEL_DOWN` (Cb = 65); swipe down (dragAmount.y positive) → `WHEEL_UP` (Cb = 64) | Matches iOS / Android / macOS natural scroll convention. `accumulatedDy += dragAmount`; thresholds at `±cellHeightPx` emit in opposing wheel direction | ✓ |
| B. Inverted (swipe up → WHEEL_UP) | Reverse-scroll convention; explicitly contradicts MOUSE-02 | |
| C. Configurable via settings | Settings toggle was already rejected at PROJECT.md level for mouse features (always-on) | |

**User's choice (auto):** Option A — recommended default. Literal mapping of MOUSE-02's "swipe up = scroll down, content follows finger."
**Notes:** Signed accumulator + opposing-sign threshold logic documented as pseudocode in 04-CONTEXT.md D-12.

---

## Main-Screen Behavior (MOUSE-06)

**Question:** When NOT on the alternate screen (or mouse reporting off), how does scrollback scrolling work?

| Option | Description | Selected |
|--------|-------------|----------|
| A. Don't install the scroll `pointerInput` at all when gates fail; termlib's internal `Scroll` GestureType handles scrollback-scroll natively | Zero app code for MOUSE-06; termlib already implements scrollback pan via its own gesture loop and `pushScrollbackLine`/`popScrollbackLine` callbacks | ✓ |
| B. Install pointerInput always; when main-screen, manually drive termlib's scrollback via some app-side hook | termlib exposes no such hook on the public `TerminalEmulator` interface; would require modifying termlib (hard constraint violation) | |
| C. Build an app-side scrollback viewer overlay on the main screen | Large scope expansion; not required by any Phase 4 acceptance criterion | |

**User's choice (auto):** Option A — recommended default. Compose routes unconsumed pointer events through sibling modifiers, so by not installing the scroll `pointerInput` when gates fail, termlib's Scroll GestureType gets the events unchallenged.
**Notes:** Flagged as Pitfall 1 for RESEARCH.md — on-device smoke test must verify termlib's scrollback scroll actually activates. If it turns out termlib needs the outer Box to have zero `pointerInput` modifiers (not just a conditionally-installed one), the planner pivots to modifier-composition via remembered `Modifier.then(...)` keyed on gate state.

---

## Claude's Discretion

Gray areas where Claude's auto-selection flagged implementation-level choices as planner's call:

- `detectVerticalDragGestures` (high-level) vs raw `awaitPointerEventScope` loop (low-level) for the scroll pointerInput
- Exact shape of the generalized `encodeSgr` (keep + add `encodeSgrWheel` vs refactor to single parameterized method)
- Whether `accumulatedDy` state is a `var` inside the coroutine scope or hoisted above it
- Whether `WheelDirection` is a new public enum in `service/` or folded into `MouseEventEncoder.kt`
- Whether to add a new test file `MouseEventEncoderWheelTest` or extend the existing `MouseEventEncoderTest` in place

## Deferred Ideas

Captured in 04-CONTEXT.md §Deferred Ideas:

- Right-click / long-press (MOUSE-V2-01)
- Drag / motion tracking (MOUSE-V2-02 / V2-03)
- Horizontal scroll / pan
- Pinch-to-zoom via Ctrl + wheel
- Fling-velocity-based wheel storm
- Settings toggle to disable scroll forwarding
- Refactor `MouseSequenceParser` + `AltScreenParser` into a shared `PrivateModeParser`
- UI exposure of `alternateScreenActive` (bridge-only for v1)
